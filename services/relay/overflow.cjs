'use strict'
// Only the operator can enable a metered provider. No billable request without a budget and fresh analytics.
const {existsSync,readFileSync}=require('node:fs')
const {monthlyUsage,mint}=require('./worker.mjs')
const file='/run/ezcall/cloudflare.json'
function overflow(access,env=existsSync(file)?JSON.parse(readFileSync(file,'utf8')):null,usage=monthlyUsage,issue=mint){
  if(env?.TURN_ENABLED!=='yes'||!Number.isSafeInteger(env?.MONTHLY_MB)||env.MONTHLY_MB<180)return null
  let pause=0,active=0,reading,measured
  async function current(date){
    if(measured && measured.date===date && measured.until>Date.now())return measured.value
    if(!reading || reading.date!==date){
      const task=Promise.resolve().then(()=>usage(env,date)).then(value=>{
        if(!Number.isSafeInteger(value)||value<0)throw Error('usage')
        measured={date,value,until:Date.now()+30000}
        return value
      }).finally(()=>{if(reading?.task===task)reading=null})
      reading={date,task}
    }
    return reading.task
  }
  return async function grant(a,b,id){
    if(!a||!b||a===b||active>=8 || Date.now()<pause)return null
    active++
    try {
      const now=new Date().toISOString(),month=now.slice(0,7)
      const actual=await current(now.slice(0,10))
      if(Date.now()<pause || new Date().toISOString().slice(0,7)!==month)return null
      const row='cloudflare_reserved_'+month
      const local=access.get('SELECT coalesce(sum(n),0) n FROM daily WHERE metric=?',row).n
      if(Math.max(local,actual)+180>=Math.floor(env.MONTHLY_MB*0.85))return null
      if(![a,b].every(d=>access.take('overflow'+d,1,7200)))return null
      access.count(row,180)
      const grants=await issue(env,Date.now()+':'+id)
      if(!Array.isArray(grants)||grants.length!==2||grants.some(g=>!g.username||!g.credential))throw Error('empty')
      access.count('cloudflare_pairs')
      return grants.map(({username,credential})=>({username,credential,provider:'cloudflare'}))
    }catch{pause=Date.now()+300000;return null}
    finally{active--}
  }
}
module.exports={overflow}
