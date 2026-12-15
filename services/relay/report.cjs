// Run from the container console. Outputs aggregate metrics only.
const {DatabaseSync}=require('node:sqlite')
const db=new DatabaseSync('/state/access.sqlite',{readOnly:true})
const days={}
for(const row of db.prepare('SELECT day,metric,n FROM daily ORDER BY day DESC').all()){
  const metrics=days[row.day]??={}
  metrics[row.metric]=row.n
}
for(const metrics of Object.values(days)){
  const known=(metrics.calls_direct||0)+(metrics.calls_turn||0)
  metrics.classifiedCalls=known
  metrics.turnPercent=known?Math.round((metrics.calls_turn||0)*10000/known)/100:null
}
const meter=require('./meter.cjs')
const snapshot=meter.snapshot()
const current=table=>db.prepare('SELECT count(*) n FROM '+table+' WHERE expires>unixepoch()').get().n
const now=Math.floor(Date.now()/1000)
const pending=current('holds')
console.log(JSON.stringify({credentials:current('leases'),pending,
  allocations:meter.valid(snapshot,now)?snapshot:null,
  admitting:meter.available(snapshot,pending,now),days},null,2))
db.close()
