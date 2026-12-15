// All reservations run synchronously inside a single Durable Object transaction.
// Every worker in an account shares its daily budget and monthly TURN allowance.
export function configure(raw) {
  const {accounts, servers, hub, cutoff = 0.85} = JSON.parse(raw)
  const id = s => typeof s === 'string' && /^[a-z0-9][a-z0-9-]{0,62}$/.test(s) && !Object.hasOwn(Object.prototype,s)
  if (!(cutoff > 0 && cutoff < 1) || !id(hub) || !accounts[hub] || !Array.isArray(servers))
    throw Error('Invalid pool')
  for (const [name, a] of Object.entries(accounts)) {
    if (!id(name) || !['requests','objects','writes','seconds','turnMB'].every(k => Number.isSafeInteger(a[k]) && a[k] > 0))
      throw Error('Missing account budget')
  }
  const names = new Set()
  for (const s of servers) {
    if (!id(s.name) || names.has(s.name) || !id(s.account) || !accounts[s.account] ||
        s.origin !== "local" && !/^https:\/\/[a-z0-9.-]+$/.test(s.origin)) throw Error('Invalid relay')
    names.add(s.name)
  }
  return {accounts,servers,hub,cutoff}
}
export const day = now => new Date(now).toISOString().slice(0,10)
export function rollover(state, now) {
  const today = day(now)
  if (state.date === today) return state
  const usage = {}
  if (state.date?.slice(0,7) === today.slice(0,7))
    for (const [id,u] of Object.entries(state.usage)) usage[id] = {turnMB:u.turnMB || 0}
  return {date:today, usage, hits:{}, failures:state.failures || {}}
}
// One hibernatable 128 MiB Hub per account, shared by every socket. Even an
// always-active Hub uses 10,800 GB-s/day. Only observed account duration belongs
// in the seconds counter. Retain all other reservations and existing ledgers.
// Reserve the ledger update plus insertion and expiry of the replay row
// with its primary key and expiry indexes, including cleanup in a later window.
export const admission = {requests:1, objects:2, writes:8}
export const sessionCost = {requests:1, objects:0, writes:0, seconds:0, turnMB:180}
export function fits(pool, state, account, cost) {
  const used = state.usage[account] || {}
  return Object.entries(pool.accounts[account]).every(([k,cap]) =>
    (k === 'turnMB' && !cost.turnMB) ||
    (used[k] || 0) + (cost[k] || 0) < Math.floor(cap * pool.cutoff))
}
export function charge(state, account, cost) {
  const used = state.usage[account] ??= {}
  for (const [k,v] of Object.entries(cost)) used[k] = (used[k] || 0) + v
}
function cost(server) {
  return server.origin === 'local' ? {turnMB:sessionCost.turnMB} : sessionCost
}
export function active(pool, state, now) {
  return pool.servers.filter(s => s.enabled !== false && !(state.failures[s.name] > now) &&
    fits(pool,state,s.account,cost(s)))
    .sort((a,b) => (state.hits[a.name]||0) - (state.hits[b.name]||0) || a.name.localeCompare(b.name))
}
export function reserve(pool,state,now) {
  const server = active(pool,state,now)[0]
  if (!server) return null
  charge(state,server.account,cost(server))
  state.hits[server.name] = (state.hits[server.name] || 0) + 1
  return server
}
// Provider measurements can only raise a current counter, never release a reservation.
export function observe(pool,state,report) {
  if (report.date !== state.date || !Object.hasOwn(pool.accounts,report.account)) throw Error('Invalid observation')
  const used = state.usage[report.account] ??= {}
  for (const [k,v] of Object.entries(report.usage)) {
    if (!Object.hasOwn(pool.accounts[report.account],k) || !Number.isSafeInteger(v) || v < 0)
      throw Error('Invalid usage')
    used[k] = Math.max(used[k] || 0, v)
  }
}
