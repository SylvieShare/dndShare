// Compare two actual staged releases on the same origin. All credentials and
// character data belong to the loopback fixture, never to the deployed service.
import assert from 'node:assert/strict'
import {once} from 'node:events'
import {mkdirSync,readFileSync,writeFileSync} from 'node:fs'
import http from 'node:http'
import {dirname,join,resolve} from 'node:path'
import {fileURLToPath} from 'node:url'
import {chromium} from 'playwright'
import {fixtureApi} from './fixture-api.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'
import {browserHost} from '../../scripts/release/browser-host.mjs'
import {activateWaiting,waitingRelease,waitForShell} from '../../scripts/release/switch-engines.mjs'

const root=fileURLToPath(new URL('../..',import.meta.url))
const [previous,candidate,output]=process.argv.slice(2)
assert.ok(previous&&candidate&&output,'Expected <previous split> <candidate split> <report directory>')
mkdirSync(output,{recursive:true})
async function release(folder){
  const dist=resolve(folder)
  assert.equal(dist,join(dirname(dist),'split'))
  const prefix=readFileSync(join(dist,'compose.html'),'utf8').match(/src="\/(static\/compose-[a-f0-9]{24})\/start.js"/)[1]
  return {prefix,host:await browserHost(root,dirname(dist),360)}
}
const owner=fixtureApi(true),guest=fixtureApi(false)
const other=fixtureApi(true,{configure:data=>{data.user.id=9}})
let api=owner,active,old,next,browser
const server=http.createServer((req,res)=>{
  if(req.url.startsWith('/api/'))return api.handle(req,res)
  active.host.serve(req,res,'split','new.dndshare.ru')
})
const key='account:7:form:item:personal:hero:notes'
const sealed='sealed-work:v1:7'
const evidence={errors:[],stages:[],passed:false}
try{
  old=await release(previous)
  next=await release(candidate)
  assert.notEqual(old.prefix,next.prefix)
  active=old
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM||undefined})
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915}})
  const page=await context.newPage()
  page.on('pageerror',err=>evidence.errors.push(err.message))
  const endpoint=origin+'/api/char/hero'
  const read=async()=>await (await page.request.get(endpoint)).json()
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:60});await page.waitForTimeout(650)}
  async function visit(name,path='/handbook'){
    const auth=page.waitForResponse(r=>r.url()===origin+'/api/user/checkAuth'&&r.ok(),{timeout:20000})
    await page.goto(origin+path)
    await auth
    await page.waitForSelector('canvas')
    await waitForShell(page,'active',active.prefix)
    assert.equal(await page.evaluate(()=>document.baseURI),origin+'/'+active.prefix+'/')
    evidence.stages.push({name,bundle:active.prefix})
    await page.waitForTimeout(2000)
  }
  async function change(to){
    active=to
    await waitingRelease(page,to.prefix)
    await activateWaiting(context,to.prefix,()=>page.goto('about:blank'))
  }
  async function record(){
    return page.evaluate(async key=>{
      const db=await new Promise((ok,fail)=>{
        const req=indexedDB.open('dndshare-compose')
        req.onerror=()=>fail(req.error)
        req.onsuccess=()=>ok(req.result)
      })
      try{
        return await new Promise((ok,fail)=>{
          const req=db.transaction('records').objectStore('records').get(key)
          req.onerror=()=>fail(req.error)
          req.onsuccess=()=>ok(req.result??null)
        })
      }finally{db.close()}
    },key)
  }
  const route='/char/hero?tab=journal'
  await visit('previous')
  const original=await read()
  const text=original.data.values.notes
  await change(next)
  await visit('upgrade',route)
  await tap(95,264)
  await tap(309,385)
  await page.keyboard.press('End')
  await page.keyboard.type('!',{delay:75})
  await page.waitForTimeout(500)
  await tap(341,252)
  await tap(334,744)
  await page.keyboard.press('End')
  await page.keyboard.type('?',{delay:75})
  const panel='<p>'+text+'!?</p>'
  for(let i=0;i<80&&JSON.parse(await record())?.fields.panel!==panel;i++)await page.waitForTimeout(100)
  const raw=await record()
  assert.deepEqual(JSON.parse(raw).fields,{content:'<p>'+text+'!</p>',panel})
  assert.equal((await read()).version,original.version)
  await page.screenshot({path:join(output,'before.png')})
  await change(old)
  await visit('rollback')
  assert.equal(await record(),raw)
  for(const [name,fixture,id] of [['expired',guest,null],['another-account',other,9],['owner',owner,7]]){
    await page.goto('about:blank')
    api=fixture
    await visit(name)
    const {profile,keys}=await profileRecords(page)
    assert.equal(profile?.user?.id??null,id)
    if(id===7){
      assert.ok(!keys.includes(sealed))
      assert.equal(await record(),raw)
    }else{
      assert.ok(keys.includes(sealed))
      assert.ok(!keys.some(k=>k.startsWith('account:7:')))
    }
  }
  await change(next)
  await visit('restore',route)
  await tap(95,264)
  await page.screenshot({path:join(output,'restored.png')})
  assert.equal(await record(),raw)
  await tap(315,883)
  await page.waitForTimeout(450)
  assert.deepEqual(JSON.parse(await record()).fields,{content:panel})
  assert.ok([owner,guest,other].every(f=>!f.requests.some(r=>r.startsWith('PATCH '))))
  const ack=page.waitForResponse(r=>r.url()===endpoint+'/data'&&r.request().method()==='PATCH',{timeout:8500})
  await tap(321,514)
  assert.ok((await ack).ok())
  const final=await read()
  assert.equal(final.version,original.version+1)
  assert.equal(final.data.values.notes,panel)
  assert.equal(await record(),null)
  assert.deepEqual(owner.requests.filter(r=>r.startsWith('PATCH ')),['PATCH /char/hero/data'])
  assert.deepEqual(evidence.errors,[])
  evidence.passed=true
  console.log('Both drafts survived worker update, rollback, expiry and account switch. Exactly one save.')
}finally{
  writeFileSync(join(output,'report.json'),JSON.stringify(evidence,null,2))
  await browser?.close()
  server.closeAllConnections()
  server.close()
  await Promise.all([old?.host.close(),next?.host.close()])
}
