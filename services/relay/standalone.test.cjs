const {createHub}=require('./standalone.cjs')
const {test}=require('node:test')
const {once}=require('node:events')
const assert=require('node:assert/strict')
const WebSocket=require('ws')
const {createHmac}=require('node:crypto')
const room='e'.repeat(64), other='f'.repeat(64)
async function setup(t, config) {
  const access={redeem:async(t,auth)=>t==='fixture'?auth[3]:null,count(){},
    lease:key=>config.full?0:config.allow?.(key)?Math.floor(Date.now()/1000)+7200:null}
  const {server,wss}=createHub({...config,access})
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const port=server.address().port
  t.after(()=>{ for (const ws of wss.clients) ws.terminate();server.close() })
  return (auth,t='fixture',retry=true)=>new WebSocket('ws://127.0.0.1:'+port+'/v1/link',{headers:{authorization:auth,'X-EZ-Ticket':t,...(retry?{'X-EZ-Relay':'retry'}:{})}})
}
test('only explicit capacity denials on a retry can reach metered overflow',async t=>{
  for(const [full,retry] of [[false,true],[true,false],[true,true]]){
    let issued=0
    const open=await setup(t,{full,turnKey:'a'.repeat(64),overflow:async()=>{
      issued++
      return [0,1].map(i=>({provider:'cloudflare',username:'u'+i,credential:'test'}))
    }})
    const peers=['s','r'].map(r=>open('EZ '+r+' '+room,'fixture',retry))
    const [a,b]=await Promise.all(peers.map(async ws=>JSON.parse((await once(ws,'message'))[0])))
    assert.equal(issued,full && retry?1:0)
    assert.equal(a.provider,issued?'cloudflare':undefined)
    assert.equal(b.username,issued?'u1':undefined)
  }
})
test('duplicate room rejected and global socket bound enforced',async t=>{
  const open=await setup(t,{capacity:1})
  async function rejection(auth) {
    const ws=open(auth)
    const [,res]=await once(ws,'unexpected-response')
    res.resume()
    return res.statusCode
  }
  assert.equal(await rejection('EZ r '+room+' '+room),400)
  const [,denied]=await once(open('EZ r '+room,'forged'),'unexpected-response')
  assert.equal(denied.statusCode,401)
  denied.resume()
  await once(open('EZ r '+room),'open')
  assert.equal(await rejection('EZ s '+room),429)
})
for (const allowed of [true,false]) test('two-key match and restricted credentials, allowed='+allowed,async t=>{
  const turnKey='x'.repeat(64)
  const open=await setup(t,{turnKey,allow:key=>allowed && key===room})
  const receiver=open('EZ r '+other+' '+room)
  const sender=open('EZ s '+room)
  const [a,b]=await Promise.all([receiver,sender].map(async ws=>JSON.parse((await once(ws,'message'))[0])))
  assert.equal(a.id,b.id)
  assert.equal(a.key,room)
  if (allowed) {
    assert.notEqual(a.username,b.username)
    assert.equal(a.credential,createHmac('sha1',turnKey).update(a.username).digest('base64'))
  } else assert.equal(a.username,undefined)
  receiver.send('a'.repeat(44))
  assert.equal((await once(receiver,'close'))[0],1008)
})
