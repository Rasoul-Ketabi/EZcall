'use strict';

const {createHash, createPrivateKey, sign} = require('node:crypto');
const http = require('node:http');
const http2 = require('node:http2');
const {DatabaseSync} = require('node:sqlite');

const minute = 60_000;
const day = 1440 * minute;
const routePattern = /^[a-f0-9]{64}$/;
const tokenPattern = /^(?:[a-f0-9]{2}){16,256}$/;
const uuidPattern = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/;

function pushServer(database, deliver, clock = Date.now) {
    database.exec(`
        CREATE TABLE IF NOT EXISTS routes (id TEXT PRIMARY KEY, token TEXT NOT NULL, expires INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS calls (route TEXT NOT NULL, id TEXT NOT NULL, sent INTEGER NOT NULL,
          PRIMARY KEY (route, id));
        CREATE INDEX IF NOT EXISTS calls_by_sent ON calls(sent);
    `);
    const route = database.prepare('SELECT token FROM routes WHERE id = ? AND expires > ?');
    const deleteRoute = database.prepare('DELETE FROM routes WHERE id = ? AND token = ?');
    const saveRoute = database.prepare(`INSERT INTO routes VALUES (?, ?, ?)
        ON CONFLICT(id) DO UPDATE SET token = excluded.token, expires = excluded.expires`);
    const claimCall = database.prepare('INSERT OR IGNORE INTO calls VALUES (?, ?, ?)');
    const rate = database.prepare('SELECT count(*) AS hits FROM calls WHERE route = ? AND sent > ?');
    const countRoutes = database.prepare('SELECT count(*) AS total FROM routes');
    const expireRoutes = database.prepare('DELETE FROM routes WHERE expires <= ?');
    const expireCalls = database.prepare('DELETE FROM calls WHERE sent < ?');

    return http.createServer(async (req, res) => {
        res.setHeader('Cache-Control', 'no-store');
        if (req.method === 'GET' && req.url === '/health') {
            res.writeHead(200).end('ok');
            return;
        }
        if (!['/v1/device', '/v1/ring'].includes(req.url)) return res.writeHead(404).end();
        if (req.method !== 'POST') return res.writeHead(405).end();
        const auth = req.headers.authorization?.match(/^Bearer ([a-f0-9]{64})$/)?.[1];
        if (!routePattern.test(auth ?? '')) return res.writeHead(401).end();
        const id = createHash('sha256').update(auth).digest('hex');
        let body = '';
        let value;
        try {
            req.setEncoding('utf8');
            for await (const chunk of req) {
                body += chunk;
                if (body.length > 1024) return res.writeHead(413).end();
            }
            value = JSON.parse(body);
        } catch { return res.writeHead(400).end(); }
        const now = clock();
        if (req.url === '/v1/device') {
            if (typeof value?.token !== 'string' || !tokenPattern.test(value.token)) return res.writeHead(400).end();
            if (value.revoke === true) {
                deleteRoute.run(id, value.token);
            } else {
                expireRoutes.run(now);
                const current = route.get(id, now);
                if (!current && countRoutes.get().total >= 10_000) return res.writeHead(503).end();
                saveRoute.run(id, value.token, now + 30 * day);
            }
            return res.writeHead(204).end();
        }
        if (typeof value?.call !== 'string' || !uuidPattern.test(value.call) ||
            typeof value?.proof !== 'string' || !routePattern.test(value.proof) ||
            !Number.isSafeInteger(value.at) || value.at < now - 20_000 || value.at > now + 10_000) {
            return res.writeHead(400).end();
        }
        const device = route.get(id, now);
        if (!device) return res.writeHead(404).end();
        expireCalls.run(now - day);
        if (rate.get(id, now - minute).hits >= 8) return res.writeHead(429).end();
        if (!claimCall.run(id, value.call, now).changes) return res.writeHead(204).end();
        let reply;
        try { reply = await deliver(device.token, {call: value.call, at: value.at, proof: value.proof}); }
        catch { return res.writeHead(502).end(); }
        if (reply.status === 410 || reply.reason === 'BadDeviceToken') deleteRoute.run(id, device.token);
        // The authorized phone still verifies the call proof. No token, number or pair credential goes in logs.
        console.info(JSON.stringify({event: 'call-push', status: reply.status, reason: reply.reason}));
        return res.writeHead(reply.status === 200 ? 204 : 502).end();
    });
}

function apnsSender(team, keyID, encodedKey) {
    const key = createPrivateKey(Buffer.from(encodedKey, 'base64'));
    let jwt;
    let issued = 0;
    let session;
    const encode = value => Buffer.from(JSON.stringify(value)).toString('base64url');
    return (token, call) => new Promise((resolve, reject) => {
        const now = Math.floor(Date.now() / 1000);
        if (now - issued >= 1800) {
            const input = `${encode({alg:'ES256', kid:keyID})}.${encode({iss:team, iat:now})}`;
            jwt = `${input}.${sign('sha256', Buffer.from(input), {key, dsaEncoding:'ieee-p1363'}).toString('base64url')}`;
            issued = now;
        }
        if (!session || session.destroyed || session.closed) {
            session = http2.connect('https://api.push.apple.com');
            session.on('error', () => {});
            session.on('goaway', () => { session?.close(); });
        }
        const request = session.request({
            ':method': 'POST', ':path': `/3/device/${token}`,
            authorization: `bearer ${jwt}`,
            'apns-topic': 'app.xcall.relay.voip', 'apns-push-type': 'voip',
            'apns-priority': '10', 'apns-expiration': '0', 'content-type': 'application/json',
        });
        let status;
        let body = '';
        request.setEncoding('utf8');
        request.setTimeout(8000, () => { request.destroy(new Error('APNs timeout')); });
        request.once('response', headers => { status = headers[':status']; });
        request.on('data', chunk => { body += chunk; });
        request.once('error', reject);
        request.once('end', () => {
            let reason;
            try { reason = JSON.parse(body).reason; } catch {}
            resolve({status, reason});
        });
        request.end(JSON.stringify({aps: {}, ...call}));
    });
}

if (require.main === module) {
    const {APNS_TEAM, APNS_KEY_ID, APNS_KEY_BASE64, PORT, EZCALL_PUSH_DATABASE} = process.env;
    if (!APNS_TEAM || !APNS_KEY_ID || !APNS_KEY_BASE64) throw new Error('Missing APNs configuration');
    process.umask(0o077);
    const database = new DatabaseSync(EZCALL_PUSH_DATABASE || 'push.sqlite');
    const server = pushServer(database, apnsSender(APNS_TEAM, APNS_KEY_ID, APNS_KEY_BASE64));
    server.requestTimeout = 12_000;
    server.listen(Number(PORT || 3000), '0.0.0.0');
}

module.exports = {pushServer};
