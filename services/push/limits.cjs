'use strict';

const {isIP} = require('node:net');

// In-memory token buckets keyed by client network. Entries disappear once they refill completely,
// and the map has a hard size cap so address rotation cannot exhaust memory.
class RateLimiter {
    constructor({capacity, perMs, maxKeys = 100_000}) {
        this.capacity = capacity;
        this.rate = capacity / perMs;
        this.maxKeys = maxKeys;
        this.buckets = new Map();
    }

    level(key, now) {
        const bucket = this.buckets.get(key);
        if (!bucket) return this.capacity;
        return Math.min(this.capacity, bucket.tokens + Math.max(0, now - bucket.at) * this.rate);
    }

    allowed(key, now) {
        return this.level(key, now) >= 1;
    }

    take(key, now) {
        const tokens = this.level(key, now);
        if (tokens < 1) return false;
        this.buckets.delete(key);
        this.buckets.set(key, {tokens: tokens - 1, at: now});
        while (this.buckets.size > this.maxKeys) this.buckets.delete(this.buckets.keys().next().value);
        return true;
    }

    prune(now) {
        for (const key of this.buckets.keys()) {
            if (this.level(key, now) >= this.capacity) this.buckets.delete(key);
        }
    }
}

// Takes from every limiter or from none, so a request refused by one limit costs nothing from the others.
function takeAll(limiters, key, now) {
    if (!limiters.every(limiter => limiter.allowed(key, now))) return false;
    for (const limiter of limiters) limiter.take(key, now);
    return true;
}

function expandIPv6(address) {
    const [head, tail = ''] = address.split('::');
    const parse = part => (part ? part.split(':') : []);
    const left = parse(head);
    const right = parse(tail);
    const last = (right.length ? right : left).at(-1) ?? '';
    if (last.includes('.')) {
        const octets = last.split('.').map(Number);
        const words = [((octets[0] << 8) | octets[1]).toString(16), ((octets[2] << 8) | octets[3]).toString(16)];
        (right.length ? right : left).splice(-1, 1, ...words);
    }
    const fill = address.includes('::') ? Array(8 - left.length - right.length).fill('0') : [];
    return [...left, ...fill, ...right].map(word => word.padStart(4, '0').toLowerCase());
}

// One key per IPv4 address and per IPv6 /64, which is the smallest block a single subscriber normally gets.
function networkKey(address) {
    const plain = String(address ?? '').replace(/^\[|\]$/g, '').replace(/%.*$/, '');
    const version = isIP(plain);
    if (version === 4) return plain;
    if (version !== 6) return 'unknown';
    const words = expandIPv6(plain);
    if (words.slice(0, 5).every(word => word === '0000') && words[5] === 'ffff') {
        const value = parseInt(words[6], 16) * 65_536 + parseInt(words[7], 16);
        return [24, 16, 8, 0].map(shift => Math.floor(value / 2 ** shift) % 256).join('.');
    }
    return `${words.slice(0, 4).join(':')}::/64`;
}

const loopback = address => /^(?:127\.|::1$|::ffff:127\.)/.test(address ?? '');

// With trustedProxies = N, the last N X-Forwarded-For hops were appended by our own proxies,
// so the right-most untrusted hop is the client address. With 'loopback', only a proxy on the same host
// is trusted, for one hop. With 0 the header is ignored.
function clientAddress(req, trustedProxies = 'loopback') {
    const peer = req.socket?.remoteAddress;
    if (trustedProxies === 'loopback') trustedProxies = loopback(peer) ? 1 : 0;
    if (!trustedProxies) return peer;
    const header = req.headers['x-forwarded-for'];
    const hops = (Array.isArray(header) ? header.join(',') : header ?? '')
        .split(',').map(hop => hop.trim()).filter(Boolean);
    if (!hops.length) return peer;
    return hops[Math.max(0, hops.length - trustedProxies)];
}

function clientKey(req, trustedProxies) {
    return networkKey(clientAddress(req, trustedProxies));
}

module.exports = {RateLimiter, takeAll, networkKey, clientAddress, clientKey};
