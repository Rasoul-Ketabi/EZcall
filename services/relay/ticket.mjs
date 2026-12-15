const spki = 'MCowBQYDK2VwAyEAfKQyaUaM4dp1HYW6XXAPg7PWf/2/iF3+qfE+W3oSdh0='
const decode = value => Uint8Array.from(atob(value.replaceAll('-','+').replaceAll('_','/')), c=>c.charCodeAt(0))
let verifier
export async function verifyTicket(ticket, auth, keyOverride) {
  if (typeof ticket !== 'string' || ticket.length > 200 ||
      !/^v2\.\d{10}\.[a-f0-9]{32}\.[a-f0-9]{32}\.[\w-]{86}$/.test(ticket)) return null
  const [,expires,id,device,sig]=ticket.split('.')
  const now=Math.floor(Date.now()/1000)
  if (+expires <= now || +expires > now+150) return null
  const key=keyOverride || (verifier ??= crypto.subtle.importKey('spki',decode(spki),'Ed25519',false,['verify']))
  const data=new TextEncoder().encode(ticket.slice(0,-87)+'\n'+auth)
  if (!await crypto.subtle.verify('Ed25519',await key,decode(sig),data)) return null
  return {id,device,expires:+expires}
}
