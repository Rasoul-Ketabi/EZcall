// One signaling process. Only device authorization, budgets and pseudonymous counters persist.
'use strict'
const http = require('node:http')
const { createHmac, randomUUID } = require('node:crypto')
const { readFileSync } = require('node:fs')
const { isIP } = require('node:net')
const { WebSocketServer, WebSocket } = require('ws')

function extraRelays(file='/run/ezcall/extra-turn.json') {
  try {
    const list=JSON.parse(readFileSync(file,'utf8'))
    if (!Array.isArray(list) || !list.every(r=>
      isIP(r.ip)===4 && !/^(0|10|127|169\.254|172\.(1[6-9]|2\d|3[01])|192\.168|100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])|22[4-9]|2[3-5]\d)\./.test(r.ip)
      && typeof r.secret==='string' && /^[a-f0-9]{64}$/.test(r.secret))) throw Error()
    return [...new Map(list.map(r=>[r.ip,r])).values()]
  } catch (e) {
    if (e.code!=='ENOENT') console.error('Ignoring invalid extra TURN configuration')
    return []
  }
}

function createHub({ capacity = 300, proxy = false, turnKey = '', access, overflow, extras=[] } = {}) {
  // A reconnect must not unlock another batch during the same lease.
  function selectRelays(room,expiry) {
    if (extras.length<=3) return extras
    const start=createHmac('sha256',turnKey).update('relays/v1/'+room+'/'+expiry)
      .digest().readUInt32BE(0)%extras.length
    return [0,1,2].map(i=>extras[(start+i)%extras.length])
  }
  const clientIp=req=>proxy ? req.headers['x-real-ip'] : req.socket.remoteAddress
  const rooms = new Map(), ips = new Map()
  const wss = new WebSocketServer({ noServer:true, maxPayload:48000, perMessageDeflate:false })
  const server = http.createServer((req, res) => {
    if (access && (req.url==='/v2/challenge'||req.url==='/v2/proof')) {
      const ip=clientIp(req)
      return access.request(req,res,isIP(ip)?ip:null)
    }
    if (req.method !== 'GET' || req.url !== '/health') return res.writeHead(404).end()
    const status = wss.clients.size < capacity ? 200 : 503
    res.writeHead(status, {'Content-Type':'application/json','Cache-Control':'no-store'})
    res.end(JSON.stringify({version:2,direct:true,turn:!!turnKey,restricted:true,proof:true}))
  })
  server.on('upgrade', async (req, stream, head) => {
    stream.on('error',()=>stream.destroy())
    const reject = code => stream.end('HTTP/1.1 ' + code + ' Rejected\r\nConnection: close\r\nRetry-After: 30\r\nContent-Length: 0\r\n\r\n')
    const auth = req.headers.authorization || ''
    if (req.url !== '/v1/link' || req.method !== 'GET' ||
        !/^EZ [sr] [a-f0-9]{64}( [a-f0-9]{64})?$/.test(auth)) return reject(400)
    const [, role, ...keys] = auth.split(' ')
    if (new Set(keys).size !== keys.length) return reject(400)
    const ip = proxy ? req.headers['x-real-ip'] : stream.remoteAddress
    if (!isIP(ip)) return reject(400)
    const bucket = ips.get(ip) || {until:0,n:0}
    if (bucket.until <= Date.now()) { bucket.until=Date.now()+60000; bucket.n=0 }
    if (!ips.has(ip) && ips.size >= 4096) return reject(429)
    ips.set(ip,bucket)
    if (++bucket.n > 60 || wss.clients.size >= capacity) return reject(429)
    if (!access || !req.headers['x-ez-ticket']) return reject(401)
    try {
      const device=await access.redeem(req.headers['x-ez-ticket'],auth)
      if(!device)return reject(401)
      if(stream.destroyed)return
      let byDevice=0,byIp=0
      for(const client of wss.clients){
        if(client.device===device)byDevice++
        if(client.ip===ip)byIp++
      }
      if(wss.clients.size>=capacity || byDevice>=8 || byIp>=40)return reject(429)
      wss.handleUpgrade(req, stream, head, ws => {
        ws.device=device
        ws.ip=ip
        ws.retryRelay=req.headers['x-ez-relay']==='retry'
        ws.supportsExtras=req.headers['x-ez-turn']==='1'
        register(ws,role,keys)
      })
    } catch {stream.destroy()}
  })
  function detach(ws) {
    for (const name of ws.names) if (rooms.get(name) === ws) rooms.delete(name)
  }
  function register(ws, role, keys) {
    ws.names = keys.map(k=>role+k)
    ws.seen = true
    ws.on('error',()=>ws.terminate())
    ws.on('pong',()=>{ws.seen=true})
    ws.on('ping',()=>{
      if(Date.now()-(ws.lastPing||0)<1000)ws.terminate()
      ws.lastPing=Date.now()
    })
    ws.on('close',()=>{
      detach(ws)
      clearTimeout(ws.deadline)
      if (ws.mate && !ws.sent) ws.mate.close(1000,'gone')
    })
    ws.on('message',(data,binary)=>{
      if (!ws.welcomed || !ws.mate || ws.mate.readyState !== WebSocket.OPEN || ws.sent || binary ||
          (role==='r' && !ws.mate.sent) || !/^[a-zA-Z0-9+/=]{40,48000}$/.test(data.toString('latin1')))
        return ws.close(1008,'invalid signal')
      ws.sent = true
      ws.mate.send(data,{binary:false})
      if (role==='r') {ws.mate.close(1000,'done'); ws.close(1000,'done')}
    })
    for (const name of ws.names) {
      const prev = rooms.get(name)
      if (prev) {detach(prev); prev.close(1000,'renewed')}
      rooms.set(name,ws)
    }
    for (const key of keys) {
      const mate = rooms.get((role==='s'?'r':'s')+key)
      if (mate?.readyState !== WebSocket.OPEN) continue
      detach(ws); detach(mate)
      ws.mate=mate; mate.mate=ws
      const id=randomUUID()
      let expiry=null
      const [sender,receiver]=role==='s'?[ws,mate]:[mate,ws]
      try {
        access.count('matches')
        if(turnKey.length>=40 && (sender.retryRelay||receiver.retryRelay)) {
          expiry=access.lease(key,sender.device,receiver.device)
        }
      } catch { /* Direct negotiation remains available if the budget is unavailable. */ }
      const welcome=(grants=null)=>{
        if(sender.readyState!==WebSocket.OPEN || receiver.readyState!==WebSocket.OPEN)return
        const selected=expiry && (sender.supportsExtras || receiver.supportsExtras) ? selectRelays(key,expiry) : []
        for (const [index,socket] of [sender,receiver].entries()) {
        socket.deadline=setTimeout(()=>socket.terminate(),60000)
        const hello={id,key}
        if (expiry) {
          // Reuse a username per device and lease so reconnects cannot multiply allocations.
          hello.username=expiry+':'+createHmac('sha256',turnKey).update(socket.device+key).digest('hex').slice(0,32)
          hello.credential=createHmac('sha1',turnKey).update(hello.username).digest('base64')
          if (socket.supportsExtras && selected.length) hello.relays=selected.map(({ip,secret})=>({
            ip, credential:createHmac('sha1',secret).update(hello.username).digest('base64')
          }))
        }
        if (grants) Object.assign(hello,grants[index])
        socket.welcomed=true
        socket.send(JSON.stringify(hello))
        }
      }
      // Only an explicit capacity denial may spend provider budget.
      if (expiry===0 && overflow && (sender.retryRelay||receiver.retryRelay))
        overflow(sender.device,receiver.device,id).then(welcome,()=>welcome())
      else welcome()
      break
    }
  }
  const clock=setInterval(()=>{
    for (const [ip,b] of ips) if (b.until<=Date.now()) ips.delete(ip)
    for (const ws of wss.clients) {
      if (!ws.seen) {ws.terminate(); continue}
      ws.seen=false
      if (ws.readyState === WebSocket.OPEN) ws.ping()
    }
  },40000)
  clock.unref()
  server.on('close',()=>clearInterval(clock))
  return {server, wss}
}
module.exports={createHub,extraRelays}
if (require.main === module) {
  const proxy = process.env.EZ_PROXY === '1'
  const turnKey = process.env.EZ_TURN_KEY_FILE ? readFileSync(process.env.EZ_TURN_KEY_FILE,'utf8').trim() : ''
  const {Access}=require('./guard.cjs')
  const usage=process.env.EZ_TURN_METER==='1'?require('./meter.cjs').snapshot:null
  const access=new Access('/state/access.sqlite',readFileSync('/run/ezcall/signer.pem'),undefined,usage)
  setInterval(()=>access.clean(),60000).unref()
  const {overflow}=require('./overflow.cjs')
  createHub({proxy,turnKey,access,extras:extraRelays(),overflow:overflow(access)}).server.listen(8841,proxy?'0.0.0.0':'127.0.0.1')
}
