// Each hostname is an alias of one existing room namespace. Never proxy admin or issuer traffic.
const origins = new Map([
  ['connect.nian.trade', 'ezcall-connect.ehsatnb.workers.dev'],
  ['connect-backup.nian.trade', 'ezcall-connect-backup.e1gszq85ysqhuo635nweegodhk-wo.workers.dev']
])

export async function forward(request, upstream = fetch) {
  const url = new URL(request.url)
  const origin = origins.get(url.hostname)
  const reject = status => new Response(null, {status})
  if (!origin || request.method !== 'GET' || url.protocol !== 'https:' || url.port || url.search)
    return reject(404)
  const headers = new Headers()
  if (url.pathname === '/v1/link') {
    const auth = request.headers.get('Authorization') || ''
    if (request.headers.get('Upgrade')?.toLowerCase() !== 'websocket' ||
        !/^EZ [sr] [a-f0-9]{64}( [a-f0-9]{64})?$/.test(auth)) return reject(400)
    // The destination sees a shared cross-zone IP. Give it a daily rate bucket without raw client IPs.
    const ip = request.headers.get('CF-Connecting-IP')
    if (ip) {
      const bucket = new TextEncoder().encode(Math.floor(Date.now()/86400000) + ':' + ip)
      const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', bucket))
      headers.set('X-EZ-Bucket', Array.from(hash.slice(0,16), b => b.toString(16).padStart(2,'0')).join(''))
    }
    const ticket=request.headers.get('X-EZ-Ticket')
    if (!ticket || ticket.length>200) return reject(401)
    headers.set('X-EZ-Ticket',ticket)
    headers.set('Authorization', auth)
    headers.set('Upgrade', 'websocket')
    for (const name of ['Sec-WebSocket-Key', 'Sec-WebSocket-Version']) {
      if (request.headers.has(name)) headers.set(name, request.headers.get(name))
    }
  } else if (url.pathname !== '/health') return reject(404)
  try {
    const response = await upstream('https://' + origin + url.pathname, {headers, redirect:'manual'})
    if (response.status >= 300 && response.status < 400) return reject(502)
    return response
  } catch { return reject(502) }
}

export default { fetch(request) { return forward(request) } }
