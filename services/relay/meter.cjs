'use strict'
// Only the collector runs in the host network namespace. The issuer reads a
// short-lived aggregate snapshot, never the coturn control plane or usernames.
const fs=require('node:fs')
const path='/state/usage/turn.json'
function parse(text) {
  if(!/^# TYPE turn_total_allocations gauge\r?$/m.test(text)) throw Error('missing gauge')
  let udp=0,stream=0
  for(const row of text.split(/\r?\n/)){
    if(!row.startsWith('turn_total_allocations{'))continue
    const m=/^turn_total_allocations\{([^}]*)\}\s+(\d+)$/.exec(row)
    if(!m)throw Error('invalid gauge')
    if(/\btype="UDP"/i.test(m[1]))udp+=Number(m[2])
    else stream+=Number(m[2])
  }
  return {udp,stream}
}
function valid(sample,now){
  return sample && [sample.udp,sample.stream,sample.at].every(v=>Number.isSafeInteger(v)&&v>=0) &&
    typeof sample.busy==='boolean' && sample.at<=now && now-sample.at<=10
}
function snapshot(){
  try{return JSON.parse(fs.readFileSync(path,'utf8'))}catch{return null}
}
// Verified on this host with 64 simultaneous TLS allocations. Budget 96
// UDP or 64 stream allocations, or a mixture. Reserve two stream equivalents
// and up to six sockets per pair while the phones gather ICE candidates.
function available(sample,pending,now){
  return valid(sample,now) && !sample.busy &&
    sample.udp*2+sample.stream*3+6*(pending+1)<=192 &&
    sample.udp+sample.stream+6*(pending+1)<=120
}
module.exports={parse,snapshot,valid,available}

if(require.main===module){
  let previous,hot=0
  async function poll(){
    try{
      const response=await fetch('http://127.0.0.1:19641/metrics',{redirect:'error',signal:AbortSignal.timeout(1200)})
      if(!response.ok)throw Error()
      const counts=parse(await response.text())
      const cpu=fs.readFileSync('/proc/stat','utf8').split('\n')[0].trim().split(/\s+/).slice(1,9).map(Number)
      const total=cpu.reduce((a,b)=>a+b,0),idle=cpu[3]
      const mem=Number(/^MemAvailable:\s+(\d+)/m.exec(fs.readFileSync('/proc/meminfo','utf8'))?.[1])
      if(!Number.isFinite(mem+total+idle))throw Error()
      if(previous){
        const busy=1-(idle-previous.idle)/Math.max(1,total-previous.total)
        hot=busy>0.80?Math.min(3,hot+1):Math.max(0,hot-1)
      }
      previous={total,idle}
      const sample={...counts,busy:hot>=2 || mem<950000,at:Math.floor(Date.now()/1000)}
      fs.writeFileSync('/usage/turn.tmp',JSON.stringify(sample),{mode:0o600})
      fs.renameSync('/usage/turn.tmp','/usage/turn.json')
    }catch{ /* stale or missing measurements close admission */ }
    setTimeout(poll,2000)
  }
  poll()
}
