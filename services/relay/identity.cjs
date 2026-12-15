'use strict'
const {createHash, createPublicKey, verify, sign, X509Certificate} = require('node:crypto')
const {readFileSync,existsSync} = require('node:fs')
const {AsnParser}=require('@peculiar/asn1-schema')
const {Certificate}=require('@peculiar/asn1-x509')
const {KeyDescription,AttestationApplicationId}=require('@peculiar/asn1-android')
const {verifyAttestation,verifyAssertion}=require('node-app-attest')
const hash=value=>createHash('sha256').update(value).digest()
const ok=value=>{if(!value)throw Error('invalid proof')}
const bytes=v=>Buffer.from(v instanceof ArrayBuffer?v:v.buffer,v.byteOffset||0,v.byteLength)
const androidRoots=new Set(['CE:DB:1C:B6:DC:89:6A:E5:EC:79:73:48:BC:E9:28:67:53:C2:B3:8E:E7:1C:E0:FB:E3:4A:9A:12:48:80:0D:FC',
  '6D:9D:B4:CE:6C:5C:0B:29:31:66:D0:89:86:E0:57:74:A8:77:6C:EB:52:5D:9E:43:29:52:0D:E1:2B:A4:BC:C0'])
const release='e8b230b36850cb4933e36ef878cb21b0c7684b90657b39cc9e79a213b3c37a8e'
const packages={'app.ezcall.android':'s','app.ezcall.receiver':'r'}
// Play re-signs Receiver bundles. These SHA-256 pins come from its active
// deployment and hybrid signing certificates, never the upload certificate.
const receiverPlay=new Set([
  '5ed6f3a28b3858647296e1f7cedc4c4e1f15070c8ffb22fb8b98834b58da3ab3',
  '1032672e3f05a94f3b4740dd05e2bf56108dde7892b39fde179733c4422cb039',
  'd1f74292d051198149f374aef478ba64ae472a8f1595ffc4044a747259787df0'
])
function allowedSigners(pkg,digests){
  if (!Object.hasOwn(packages,pkg) || !digests.length) return false
  if (digests.length===1 && digests[0]===release) return true
  return pkg==='app.ezcall.receiver' && digests.every(d=>receiverPlay.has(d))
}
const apple={teamIdentifier:'SB858X98F2',bundleIdentifier:'app.xcall.relay',allowDevelopmentEnvironment:false}
let crl,refreshing
async function revocations(){
  if (crl && crl.until>Date.now()) return crl.entries
  refreshing ??= (async()=>{
    const r=await fetch('https://android.googleapis.com/attestation/status',{redirect:'error',signal:AbortSignal.timeout(6000)})
    ok(r.ok)
    const {entries}=await r.json()
    ok(entries && Object.keys(entries).length>0)
    crl={entries,until:Date.now()+3600000}
    return entries
  })().finally(()=>{refreshing=null})
  return refreshing
}
function validateAndroid(desc,pkg,nonce){
  const hw=desc.teeEnforced
  ok([1,2].includes(desc.attestationSecurityLevel) && [1,2].includes(desc.keymasterSecurityLevel))
  ok(hw.rootOfTrust?.deviceLocked===true && hw.rootOfTrust.verifiedBootState===0 && hw.origin===0)
  ok(bytes(desc.attestationChallenge).equals(Buffer.from(nonce)))
  const encoded=desc.softwareEnforced.attestationApplicationId
  ok(encoded)
  const app=AsnParser.parse(bytes(encoded),AttestationApplicationId)
  ok(app.packageInfos.length===1 && bytes(app.packageInfos[0].packageName).toString()===pkg)
  ok(allowedSigners(pkg,app.signatureDigests.map(d=>bytes(d).toString('hex'))))
}
async function hardware(chain,pkg,nonce,key){
  ok(Array.isArray(chain) && chain.length>=2 && chain.length<=8)
  const certs=chain.map(c=>new X509Certificate(Buffer.from(c,'base64')))
  ok(androidRoots.has(certs.at(-1).fingerprint256))
  ok(certs[0].publicKey.equals(key) && !certs[0].ca)
  const serials=[]
  for(let i=certs.length-1;i>=0;i--){
    const c=certs[i],parent=certs[i+1]||c
    ok(Date.parse(c.validFrom)<=Date.now() && Date.parse(c.validTo)>=Date.now())
    ok(parent.ca && c.checkIssued(parent) && c.verify(parent.publicKey))
    serials.push(c.serialNumber.toLowerCase().replace(/^0+/,''))
    const extensions=AsnParser.parse(c.raw,Certificate).tbsCertificate.extensions||[]
    const descriptions=extensions.filter(e=>e.extnID==='1.3.6.1.4.1.11129.2.1.17')
    // Reject a leaf appended below another attestation extension.
    ok(descriptions.length===(i===0?1:0))
    if(i===0) validateAndroid(AsnParser.parse(bytes(descriptions[0].extnValue),KeyDescription),pkg,nonce)
  }
  await checkSerials(serials)
  return serials
}
async function checkSerials(serials){
  const revoked=await revocations()
  ok(!serials.some(s=>Object.hasOwn(revoked,s)))
}
const googleKey='/run/ezcall/google.pem'
let oauth
const b64=obj=>Buffer.from(JSON.stringify(obj)).toString('base64url')
async function googleToken(){
  if(oauth && oauth.exp>Date.now())return oauth.value
  const iat=Math.floor(Date.now()/1000), aud='https://oauth2.googleapis.com/token'
  const jwt=b64({alg:'RS256',typ:'JWT'})+'.'+b64({iss:'ezcall-verifier@ezcall-integrity.iam.gserviceaccount.com',
    scope:'https://www.googleapis.com/auth/playintegrity',aud,iat,exp:iat+3600})
  const assertion=jwt+'.'+sign('sha256',Buffer.from(jwt),readFileSync(googleKey)).toString('base64url')
  const response=await fetch(aud,{method:'POST',body:new URLSearchParams({grant_type:'urn:ietf:params:oauth:grant-type:jwt-bearer',assertion}),
    signal:AbortSignal.timeout(5500),redirect:'error'})
  ok(response.ok)
  const {access_token,expires_in}=await response.json()
  ok(access_token && expires_in>120)
  oauth={value:access_token,exp:Date.now()+(expires_in-90)*1000}
  return access_token
}
function validatePlay(result,pkg,payload,now=Date.now()){
  const {appIntegrity:a,requestDetails:r,deviceIntegrity:d}=result
  ok(r.requestPackageName===pkg && r.requestHash===hash(payload).toString('base64url') &&
    Math.abs(now-Number(r.timestampMillis))<120000)
  ok(a.packageName===pkg && a.appRecognitionVerdict==='PLAY_RECOGNIZED' &&
    allowedSigners(pkg,a.certificateSha256Digest.map(d=>Buffer.from(d,'base64url').toString('hex'))))
  ok(d.deviceRecognitionVerdict.includes('MEETS_DEVICE_INTEGRITY'))
}
async function play(token,pkg,payload){
  ok(existsSync(googleKey) && typeof token==='string' && token.length>100 && token.length<20000)
  const response=await fetch('https://playintegrity.googleapis.com/v1/'+pkg+':decodeIntegrityToken',
    {method:'POST',redirect:'error',signal:AbortSignal.timeout(6500),headers:{Authorization:'Bearer '+await googleToken(),
      'Content-Type':'application/json'},body:JSON.stringify({integrity_token:token})})
  ok(response.ok)
  validatePlay((await response.json()).tokenPayloadExternal,pkg,payload)
}
async function verifyDevice(input,payload,saved,allowPlay){
  const {platform,id,signature,nonce,pkg}=input
  if(platform==='ios'){
    let publicKey=saved?.key
    if(!saved){
      const assertion=verifyAttestation({...apple,attestation:Buffer.from(input.attestation,'base64'),challenge:payload,keyId:id})
      publicKey=assertion.publicKey
    }
    const result=verifyAssertion({...apple,assertion:Buffer.from(signature,'base64'),payload,publicKey,signCount:saved?.count||0})
    return {role:'r',key:publicKey,count:result.signCount,method:'apple'}
  }
  ok(platform==='android' && Object.hasOwn(packages,pkg))
  const key=createPublicKey({key:Buffer.from(input.publicKey,'base64'),format:'der',type:'spki'})
  const der=key.export({format:'der',type:'spki'})
  ok(key.asymmetricKeyDetails?.namedCurve==='prime256v1' && hash(der).toString('base64')===id)
  ok(verify('sha256',payload,key,Buffer.from(signature,'base64')))
  const record={key:der.toString('base64'),role:packages[pkg],count:0}
  if(saved){
    ok(saved.key===record.key && record.role===saved.role)
    if(saved.method==='hardware') await checkSerials(saved.serials)
    return saved
  }
  if(input.play && allowPlay()){
    try{await play(input.play,pkg,payload);return {...record,method:'play'}}catch{ /* Require independent hardware proof below. */ }
  }
  return {...record,method:'hardware',serials:await hardware(input.chain,pkg,nonce,key)}
}
module.exports={hash,verifyDevice,validatePlay,validateAndroid,googleToken,revocations}
