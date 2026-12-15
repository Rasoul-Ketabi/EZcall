// Synthetic peers only. No real pairing keys, contacts or microphone input.
const {randomBytes, randomUUID, createHmac, createCipheriv, createDecipheriv} = require('node:crypto')
const assert = require('node:assert/strict')
const WebSocket = require('ws')
const local = !process.argv[2] || process.argv[2].startsWith('--')
let endpoint = process.argv[2], hub, access
const forceRelay=process.argv.includes('--relay')
const secret = local && !forceRelay ? randomBytes(32) : Buffer.from(process.env.EZCALL_TEST_KEY || '', 'hex')
assert.equal(secret.length,32)
const mac = label => createHmac('sha256',secret).update(label).digest()
const room = mac('ezcall/v1/room').toString('hex')
if (process.argv.includes('--room')) {
  assert.ok(forceRelay)
  process.stdout.write(room)
  process.exit(0)
}
const watchdog = setTimeout(()=>{ console.error('Signaling timeout'); process.exit(1) },30000)
const peers = []
let page, browser
const configs={}
async function exchange(role,sdp) {
  if (!page) {
    if (sdp) assert.equal(sdp,'test '+(role==='s'?'r':'s'))
    return 'test '+role
  }
  return page.evaluate(async ({role,sdp,ice})=>{
    if (!window.links) window.links={}
    if (!links[role]) {
      const pc=new RTCPeerConnection(ice ? {iceTransportPolicy:'relay',iceServers:[ice]} :
        {iceServers:[{urls:"stun:stun.cloudflare.com:3478"}]})
      const control=pc.createDataChannel('control',{negotiated:true,id:0})
      const audio=pc.createDataChannel('audio',{negotiated:true,id:2,ordered:false,maxRetransmits:0})
      const received=[]
      links[role]={pc,control,audio,received}
      if (ice) {
        pc.onicecandidateerror=e=>console.log(role,'TURN error',e.errorCode)
        pc.onicecandidate=e=>{ if (e.candidate) console.log(role,'candidate',e.candidate.type,e.candidate.relayProtocol) }
        pc.oniceconnectionstatechange=()=>console.log(role,'ICE',pc.iceConnectionState)
      }
      for (const channel of [control,audio]) {
        channel.binaryType='arraybuffer'
        channel.onmessage=e=>received.push([channel.id,...new Uint8Array(e.data)])
      }
    }
    const {pc}=links[role]
    if (sdp) await pc.setRemoteDescription({type:role==='r'?'offer':'answer',sdp})
    if (sdp && role==='s') return
    await pc.setLocalDescription()
    await new Promise(resolve=>{
      pc.onicegatheringstatechange=()=>{if(pc.iceGatheringState==='complete')resolve()}
      setTimeout(resolve,ice ? 11000 : 4500)
    })
    if (ice) {
      console.log(role, 'gather',pc.iceGatheringState,'servers', ice.urls.length)
      if (!pc.localDescription.sdp.includes(' typ relay')) throw Error('TURN relay candidate missing')
    }
    return pc.localDescription.sdp
  },{role,sdp,ice:configs[role]})
}
function run(role) {
  return new Promise((resolve,reject)=>{
    const url = !local && role === 'r' && process.env.EZCALL_TEST_RECEIVER || endpoint
    const auth='EZ '+role+' '+room
    let ticket
    if (local) {
      const prefix=['v2',Math.floor(Date.now()/1000)+60,randomBytes(16).toString('hex'),randomBytes(16).toString('hex')].join('.')
      ticket=prefix+'.'+require('node:crypto').sign(null,Buffer.from(prefix+'\n'+auth),access.signer).toString('base64url')
    } else {
      assert.equal(new URL(url).protocol,'wss:')
      ticket=process.env['EZCALL_TEST_TICKET_'+role.toUpperCase()]
      assert.ok(ticket,'Supply fresh sender and receiver tickets for this test room')
    }
    const headers={Authorization:auth,'X-EZ-Ticket':ticket}
    if(forceRelay) headers['X-EZ-Relay']='retry'
    const ws = new WebSocket(url,{headers})
    peers.push(ws)
    let id
    function send(sdp) {
      const iv=randomBytes(12)
      const box=createCipheriv('aes-256-gcm',mac('ezcall/v1/sdp/'+id+'/'+role),iv)
      ws.send(Buffer.concat([iv,box.update(sdp),box.final(),box.getAuthTag()]).toString('base64'))
    }
    ws.on('unexpected-response',(_,r)=>reject(Error('HTTP '+r.statusCode)))
    ws.on('error',reject)
    ws.on('message',async message=>{
      try {
      if (!id) {
        const hello=JSON.parse(message)
        assert.equal(hello.key,room)
        if (forceRelay) {
          if (!hello.username || !hello.credential) throw Error('TURN grant unavailable')
          configs[role]={username:hello.username,credential:hello.credential,
            urls:(process.env.EZCALL_TEST_TURN || 'turn.cloudflare.com').split(',').flatMap(host=>[
              'turn:'+host+':3478?transport=udp','turn:'+host+':3478?transport=tcp',
              'turns:'+host+':5349?transport=tcp','turns:'+host+':443?transport=tcp'])
              .filter(url=>!process.env.EZCALL_TURN_MODE || url.includes(process.env.EZCALL_TURN_MODE))}
        }
        id=hello.id
        assert.equal(id.length,randomUUID().length)
        if (role==='s') send(await exchange(role))
        return
      }
      const other = role==='s'?'r':'s'
      const bytes=Buffer.from(message.toString(),'base64')
      const box=createDecipheriv('aes-256-gcm',mac('ezcall/v1/sdp/'+id+'/'+other),bytes.subarray(0,12))
      box.setAuthTag(bytes.subarray(-16))
      const response=await exchange(role,Buffer.concat([box.update(bytes.subarray(12,-16)),box.final()]).toString())
      if (role==='r') send(response)
      resolve(id)
      } catch(e) { reject(e) }
    })
  })
}
async function main(){
  if(local){
    assert.ok(!forceRelay,'Forced relay requires an authorized WSS target')
    const {privateKey}=require('node:crypto').generateKeyPairSync('ed25519')
    const {Access}=require('./guard.cjs')
    access=new Access(':memory:',privateKey.export({format:'pem',type:'pkcs8'}))
    hub=require('./standalone.cjs').createHub({access})
    await new Promise((resolve,reject)=>hub.server.once('error',reject).listen(0,'127.0.0.1',resolve))
    endpoint='ws://127.0.0.1:'+hub.server.address().port+'/v1/link'
  }
  if(forceRelay || process.argv.includes('--rtc')){
    browser=await require('playwright-core').chromium.launch()
    page=await browser.newPage()
    if (forceRelay) page.on('console',message=>{
      if (/^[sr] (gather|ICE|candidate|TURN error) /.test(message.text())) console.log(message.text())
    })
  }
  const [a,b]=await Promise.all([run('s'),run('r')])
  assert.equal(a,b)
  console.log('Both peers authenticated the encrypted exchange')
  if (!page) return
  await page.waitForFunction(()=>Object.values(links).every(l=>[l.control,l.audio].every(c=>c.readyState==='open')))
  await page.evaluate(()=>{
    for(const [role,l] of Object.entries(links)) for(const ch of [l.control,l.audio])
      ch.send(new Uint8Array([role.charCodeAt(0),ch.id,255]))
  })
  await page.waitForFunction(()=>Object.values(links).every(l=>l.received.length===2))
  for (const role of ['s','r']) {
    const source=(role==='s'?'r':'s').charCodeAt(0)
    assert.deepEqual(await page.evaluate(role=>links[role].received.sort(),role),[[0,source,0,255],[2,source,2,255]])
  }
  console.log('Both WebRTC peers exchanged control and synthetic audio packets')
}
main().catch(e=>{ console.error(e.message); process.exitCode=1 }).finally(async()=>{
  await browser?.close()
  clearTimeout(watchdog)
  for(const p of peers) p.terminate()
  hub?.server.close()
  access?.db.close()
})
