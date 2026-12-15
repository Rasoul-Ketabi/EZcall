import {test} from 'node:test'
import assert from 'node:assert/strict'
import {forward} from './domains.mjs'
import {limitKey} from './worker.mjs'

test('shared cross-zone traffic uses distinct server-supplied rate buckets only for our zone', async () => {
  const headers = new Headers({'cf-connecting-ip':'192.0.2.1','x-ez-bucket':'a'.repeat(32),
    'cf-worker':'nian.trade', authorization:'EZ s '+'1'.repeat(64),upgrade:'websocket','x-ez-ticket':'fixture'})
  assert.equal(limitKey(headers),'192.0.2.1')
  const keys = []
  for (const ip of ['192.0.2.1','192.0.2.2']) {
    headers.set('cf-connecting-ip',ip)
    await forward(new Request('https://connect.nian.trade/v1/link',{headers}), async (_, opts) => {
      const h=opts.headers
      h.set('cf-connecting-ip','2a06:98c0:3600::103')
      h.set('cf-worker','other.test')
      keys.push(limitKey(h))
      h.set('cf-worker','nian.trade')
      keys.push(limitKey(h))
      return new Response()
    })
  }
  assert.equal(keys.length,4)
  assert.equal(keys[0],keys[2])
  assert.match(keys[1],/^nian:[0-9a-f]{32}$/)
  assert.notEqual(keys[1],keys[3])
})

test('each alias reaches its existing hub with a restricted WebSocket handshake', async () => {
  for (const [prefix, target] of [['connect','ezcall-connect.ehsatnb'], ['connect-backup','ezcall-connect-backup.e1gszq85ysqhuo635nweegodhk-wo']]) {
    const authorization = 'EZ r ' + 'c'.repeat(64)
    const headers = {authorization, upgrade:'websocket', 'x-ez-ticket':'fixture', cookie:'omit'}
    const reply = await forward(new Request('https://' + prefix + '.nian.trade/v1/link',{headers}), async (url, opts) => {
      assert.equal(url,'https://' + target + '.workers.dev/v1/link')
      assert.equal(opts.headers.get('authorization'),authorization)
      assert.equal(opts.headers.has('cookie'),false)
      assert.equal(opts.redirect,'manual')
      return new Response(null,{status:429, headers:{'Retry-After':'60'}})
    })
    assert.equal(reply.status,429)
    assert.equal(reply.headers.get('Retry-After'),'60')
  }
})

test('gateway rejects unexpected destinations, administration, bad handshakes and redirects', async () => {
  let calls = 0
  const redirect = async () => { calls++; return Response.redirect('https://example.org/') }
  for (const path of ['other.nian.trade/health','connect.nian.trade/v1/status','connect.nian.trade/v1/issue',
    'connect.nian.trade/v1/link','connect.nian.trade/health?target=bad']) {
    assert.ok((await forward(new Request('https://'+path),redirect)).status >= 400)
  }
  assert.equal(calls,0)
  assert.equal((await forward(new Request('https://connect.nian.trade/health'),redirect)).status,502)
  assert.equal(calls,1)
})
