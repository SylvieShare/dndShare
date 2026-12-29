import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,actor,tap}=await sessionFixture(origin,hero,'public-sheet')
const version=actor+'/version'
const deepLink=origin+'/char/'+hero+'?tab=personality'

async function open(page,path){
  const read=page.waitForResponse(r=>r.url()===actor)
  await page.goto(path)
  assert.ok((await read).ok())
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
}
async function resume(page){
  // Headless Chromium keeps every tab visible. Exercise the same visibility
  // events the web entry point receives, including a return before the next frame.
  await page.evaluate(()=>{
    for(const visibilityState of ['hidden','visible']){
      Object.defineProperty(document,'visibilityState',{configurable:true,value:visibilityState})
      document.dispatchEvent(new Event('visibilitychange'))
    }
    delete document.visibilityState
  })
}
async function check(page,status){
  const reply=page.waitForResponse(r=>r.url()===version,{timeout:8500})
  await resume(page)
  assert.equal((await reply).status(),status)
  await page.waitForTimeout(800)
}
async function noForeignSheet(page){
  const {keys}=await profileRecords(page)
  assert.ok(!keys.some(k=>k.endsWith(':sheet:'+hero)||k.endsWith(':sheet-library:'+hero)))
}
const clip={x:22,y:7,width:294,height:60}
try{
  const owner=await login('owner'),reader=await login('guest')
  const anon=await browser.newPage({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers:'block'})
  anon.on('pageerror',err=>errors.push(err.message))
  const visibility=async publicVisible=>{
    const result=await owner.request.put(actor+'/public',{data:{publicVisible}})
    assert.equal(result.status(),204)
  }
  await visibility(true)
  await open(reader,deepLink)
  const readerId=(await profileRecords(reader)).profile.user.id
  await noForeignSheet(reader)
  await shot(reader,'reader')
  const shown=await reader.screenshot({clip})
  assert.equal(requests.filter(row=>row.endsWith('/version')).length,0)
  await check(reader,200)
  assert.equal(requests.filter(row=>row.endsWith('GET /api/char/'+hero)).length,1)
  const saved=await json(await owner.request.get(actor))
  const update=await owner.request.patch(actor+'/data',{data:{
    baseVersion:saved.version,mutationId:randomUUID(),
    patches:[{op:'set',path:['values','name'],value:'Заря'},{op:'set',path:['values','person_origin'],value:'Проводник'}]}})
  assert.equal(update.status(),200)
  const refreshed=reader.waitForResponse(r=>r.url()===actor,{timeout:9000})
  await check(reader,200)
  assert.equal((await json(await refreshed)).data.values.name,'Заря')
  assert.ok(reader.url().endsWith('?tab=personality'))
  await shot(reader,'updated')
  const updated=await reader.screenshot({clip})
  assert.ok(!shown.equals(updated))
  await noForeignSheet(reader)

  await open(anon,origin+'/char/'+hero+'/print')
  await shot(anon,'print')
  const paper=await anon.screenshot()
  await visibility(false)
  await check(reader,401)
  await check(anon,401)
  await shot(reader,'revoked')
  await shot(anon,'print-revoked')
  assert.ok(!(await reader.screenshot({clip})).equals(updated))
  assert.ok(!(await anon.screenshot()).equals(paper))
  const auth=await json(await reader.request.get(origin+'/api/user/checkAuth'))
  assert.ok(auth.auth)
  assert.equal(auth.user.id,readerId)
  assert.equal((await profileRecords(reader)).profile.user.id,readerId)
  await noForeignSheet(reader)
  await noForeignSheet(anon)
  await tap(anon,325,158)
  await shot(anon,'login')
  await tap(anon,72,677)
  await anon.keyboard.type('release-owner',{delay:35})
  await tap(anon,78,747)
  await anon.keyboard.type('local-owner-pass',{delay:35})
  const authenticated=anon.waitForResponse(r=>r.url()===origin+'/api/user/auth',{timeout:8500})
  const restored=anon.waitForResponse(r=>r.url()===actor && r.ok(),{timeout:10000})
  await tap(anon,333,884)
  assert.ok((await json(await authenticated)).auth)
  assert.equal((await json(await restored)).data.values.name,'Заря')
  assert.ok(anon.url().endsWith('/char/'+hero+'/print'))
  await anon.waitForTimeout(1400)
  await shot(anon,'print-as-owner')
  assert.ok((await profileRecords(anon)).keys.some(key=>key.endsWith(':sheet:'+hero)))
  assert.deepEqual(errors,['guest 401 /api/char/'+hero+'/version'])
  assert.ok(!requests.some(r=>r.includes(' PATCH ')||r.includes(' PUT ')))
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
