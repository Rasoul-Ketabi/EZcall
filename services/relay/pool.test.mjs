import test from 'node:test'
import assert from 'node:assert/strict'
import {configure,rollover,admission,charge,fits,reserve,active,observe} from './pool.mjs'
import worker,{Hub,monthlyUsage,authorizedRoom} from './worker.mjs'
import fs from 'node:fs'

const now = Date.parse('2026-12-13T23:59:59Z')
const raw = JSON.parse(fs.readFileSync(new URL('./wrangler.jsonc',import.meta.url))).vars.POOL
function setup() {
  const config = JSON.parse(raw)
  config.accounts.other = {...config.accounts.team}
  config.servers.push({name:'second',account:'team',origin:'https://test.example'},
    {name:'third',account:'other',origin:'https://other.example'})
  return [configure(JSON.stringify(config)),rollover({},now)]
}

test('drain every worker on one account before daily cutoff, admit healthy alternative',()=>{
  const [pool,state]=setup()
  charge(state,'team',{requests:84999})
  assert.equal(fits(pool,state,'team',admission),false)
  charge(state,'team',{requests:1})
  assert.deepEqual(active(pool,state,now).map(s=>s.name),['third'])
  assert.equal(reserve(pool,state,now).name,'third')
  assert.equal(active(pool,rollover(state,now+1000),now+1000).length,3)
})
test('writes, duration and DO requests independently close admission',()=>{
  for (const k of ['writes','seconds','objects']) {
    const [pool,state]=setup()
    charge(state,'team',{[k]:pool.accounts.team[k]*0.85-(admission[k] || 0)})
    assert.equal(fits(pool,state,'team',admission),false)
  }
})
test('existing 11049-socket ledger reopens without resetting other budgets',()=>{
  const [pool,state]=setup()
  charge(state,'team',{seconds:11049,requests:11049,writes:22098,objects:22098})
  assert.ok(fits(pool,state,'team',admission))
  charge(state,'team',admission)
  assert.equal(state.usage.team.seconds,11049)
  assert.equal(state.usage.team.writes,22106)
  observe(pool,state,{date:state.date,account:'team',usage:{seconds:11050}})
  assert.equal(fits(pool,state,'team',admission),false)
})
test('fresh daily budget stops before writes or object requests hit 85 percent',()=>{
  const [pool,state]=setup()
  assert.equal(admission.writes,8)
  charge(state,'team',{requests:10623,writes:84984,objects:21246})
  assert.ok(fits(pool,state,'team',admission))
  charge(state,'team',admission)
  assert.equal(fits(pool,state,'team',admission),false)
})
test('a socket from before ticket enforcement cannot forward a description',()=>{
  const hub=new Hub({}, {POOL:raw,TURN_ENABLED:'no'})
  let closed
  hub.webSocketMessage({deserializeAttachment:()=>({id:'old',at:Date.now()}),close:code=>{closed=code}},'a'.repeat(60))
  assert.equal(closed,1008)
})
test('month survives midnight, cannot decrease reported use, no allocation past cutoff',()=>{
  const [pool,state]=setup()
  for (const account of Object.keys(pool.accounts)) {
    const report={account,date:state.date,usage:{turnMB:849900}}
    observe(pool,state,report)
    observe(pool,state,{...report,usage:{turnMB:0}})
    assert.throws(()=>observe(pool,state,{...report,date:'2025-01-01'}))
  }
  assert.equal(reserve(pool,rollover(state,now+1000),now+1000),null)
  assert.ok(reserve(pool,rollover(state,Date.UTC(2027,0)),Date.UTC(2027,0)))
})
test('rotate, cool down failed node, restore and respect administrative disable',()=>{
  const [pool,state]=setup()
  assert.equal(reserve(pool,state,now).name,'ezcall-connect')
  assert.equal(reserve(pool,state,now).name,'second')
  pool.servers[1].enabled=false
  state.failures.third=now+1000
  assert.equal(reserve(pool,state,now).name,'ezcall-connect')
  assert.equal(reserve(pool,state,now+1001).name,'third')
})
test('admin endpoints and invalid sockets fail closed',async()=>{
  for (const path of ['status','usage','link']) {
    const res=await worker.fetch(new Request('https://localhost/v1/'+path),{POOL:raw,HUB:{}})
    assert.ok([403,400].includes(res.status))
  }
})
test('TURN disabled still lets paired endpoints negotiate without issuing credentials',async()=>{
  const hub=new Hub({}, {POOL:raw,TURN_ENABLED:'no'})
  const values=[]
  const peer={readyState:1,send:v=>values.push(JSON.parse(v))}
  await hub.start([peer,peer],'session','room')
  assert.deepEqual(values,[{id:'session',key:'room'},{id:'session',key:'room'}])
})

test('monthly TURN exhaustion keeps direct signaling available',()=>{
  const [pool,state]=setup()
  charge(state,'team',{turnMB:1000000})
  assert.equal(fits(pool,state,'team',admission),true)
  assert.deepEqual(active(pool,state,now).map(s=>s.name),['third'])
})
test('disabled TURN ignores stale provider keys for health and issuance',async()=>{
  const env={TURN_KEY_ID:'unused',TURN_TOKEN:'unused',TURN_ENABLED:'no'}
  const health=await worker.fetch(new Request('https://localhost/health'),env)
  assert.equal((await health.json()).turn,false)
  const issue=await worker.fetch(new Request('https://localhost/v1/issue',{method:'POST'}),env)
  assert.equal(issue.status,403)
})
test('temporary issuer failure cools down and returns direct connection details',async()=>{
  const ledger=rollover({},now)
  const hub=new Hub({}, {POOL:raw,TURN_TEST_ROOM:'a'.repeat(64),TURN_ENABLED:'yes',TURN_KEY_ID:'unused',TURN_TOKEN:'unused',ANALYTICS_TOKEN:'unused',ACCOUNT_ID:'a'.repeat(32)})
  hub.syncUsage=async()=>{}
  hub.change=fn=>fn(ledger,now)
  const result=[]
  const peer={readyState:1,send:v=>result.push(JSON.parse(v))}
  const saved=globalThis.fetch
  try {
    globalThis.fetch=async()=>new Response(null,{status:503})
    await hub.start([peer,peer],'session','a'.repeat(64))
    assert.deepEqual(result,[{id:'session',key:'a'.repeat(64)},{id:'session',key:'a'.repeat(64)}])
    assert.equal(active(hub.pool,ledger,now).length,0)
    assert.equal(active(hub.pool,ledger,now+300001).length,1)
  } finally {globalThis.fetch=saved}
})

test('analytics rounds up, fails closed and never sends the issuer key',async()=>{
  const saved=globalThis.fetch
  const env={TURN_ENABLED:'yes',TURN_KEY_ID:'unused',TURN_TOKEN:'unused',ANALYTICS_TOKEN:'read-only',ACCOUNT_ID:'a'.repeat(32)}
  try {
    globalThis.fetch=async(url,options)=>{
      assert.equal(options.headers.Authorization,'Bearer read-only')
      assert.ok(JSON.parse(options.body).query.includes('2026-12-01'))
      return Response.json({data:{viewer:{accounts:[{callsTurnUsageAdaptiveGroups:[{sum:{egressBytes:1000001}}]}]}}})
    }
    assert.equal(await monthlyUsage(env,'2026-12-13'),2)
    globalThis.fetch=async()=>Response.json({errors:[{}]})
    await assert.rejects(monthlyUsage(env,'2026-12-13'))
  } finally {globalThis.fetch=saved}
})

test('knowing a room alone cannot obtain a paid credential',async()=>{
  const key='b'.repeat(64)
  assert.equal(await authorizedRoom({},key),false)
  assert.equal(await authorizedRoom({TURN_TEST_ROOM:'a'.repeat(64)},key),false)
  assert.equal(await authorizedRoom({ENTITLEMENTS:{fetch:async()=>new Response(null,{status:204})}},key),true)
  assert.equal(await authorizedRoom({ENTITLEMENTS:{fetch:async()=>{throw Error()}}},key),false)
})
test('authorized synthetic pair receives distinct temporary credentials',async()=>{
  const key='b'.repeat(64),ledger=rollover({},now),saved=globalThis.fetch
  const hub=new Hub({}, {POOL:raw,TURN_TEST_ROOM:key,TURN_ENABLED:'yes',TURN_KEY_ID:'unused',TURN_TOKEN:'unused',ANALYTICS_TOKEN:'unused',ACCOUNT_ID:'a'.repeat(32)})
  hub.change=fn=>fn(ledger,now)
  hub.syncUsage=async()=>{}
  const result=[],peer={readyState:1,send:v=>result.push(JSON.parse(v))}
  try {
    globalThis.fetch=async(_,options)=>{
      const body=JSON.parse(options.body)
      assert.equal(body.ttl,7200)
      return Response.json({iceServers:[{username:body.customIdentifier,credential:'temporary'}]})
    }
    await hub.start([peer,peer],'00000000-0000-0000-0000-000000000000',key)
    assert.equal(result.length,2)
    assert.notEqual(result[0].username,result[1].username)
    assert.equal(result[1].credential,'temporary')
    assert.equal(ledger.usage.team.turnMB,180)
  } finally {globalThis.fetch=saved}
})
