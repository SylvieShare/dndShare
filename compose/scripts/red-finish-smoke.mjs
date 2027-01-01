// Exercise restored Compose drafts through the real wizard, preview and creation transport.
// Input drafts and expected documents are emitted by SystemContractsTest from the RED catalogue.
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import {chromium,firefox,webkit} from 'playwright'
import {waitForCanvasLabel,waitForPrimaryAction} from './canvas-actions.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {fixtureServer} from './fixture-server.mjs'
import {redFixture,normalizeRedDocument as normalized} from './red-fixture.mjs'
import {createsCharacter,creationResponse} from './wizard-requests.mjs'

const read=file=>JSON.parse(fs.readFileSync(new URL('../'+file,import.meta.url)))
const matrix=read('rules/build/test-red/finish-matrix.json')
const roles=read('shared/content/rules/red.json').templates
const key='account:7:red-wizard:4'
const methods=['streetrat','edgerunner','complete']
assert.equal(roles.length,10)
assert.deepEqual(matrix.map(({draft:d})=>d.role+'/'+d.method).sort(),
  roles.flatMap(role=>methods.map(method=>role.key+'/'+method)).sort())
const catalogue=redFixture()
const api=fixtureApi(true)
// A service worker may bypass page.route. Always serve the same complete
// catalogue to the page and the worker, including on cold reload.
let catalogueGate
const server=fixtureServer({async handle(req,res){
  if(req.method!=='GET'||req.url!=='/api/cyberpunk-red/catalogue')return api.handle(req,res)
  if(catalogueGate)await catalogueGate
  res.writeHead(200,{'Content-Type':'application/json','Cache-Control':'no-store'})
  res.end(JSON.stringify({items:catalogue}))
}})
const engine=process.env.DND_TEST_ENGINE||'chromium'
const browser=await ({chromium,firefox,webkit})[engine].launch(engine==='chromium'?{executablePath:process.env.DND_TEST_CHROMIUM||undefined}:{})
const output=fs.mkdtempSync(path.resolve('build/red-finish-'+engine+'-'))
console.log(output)
const writes=()=>api.requests.filter(createsCharacter)
const storage=(page,value)=>page.evaluate(([key,value])=>new Promise((resolve,reject)=>{
  const open=indexedDB.open('dndshare-compose')
  open.onerror=()=>reject(open.error)
  open.onsuccess=()=>{
    const db=open.result
    const tx=db.transaction('records',value?'readwrite':'readonly')
    const records=tx.objectStore('records')
    if(value)records.put(JSON.stringify(value),key)
    const row=records.get(key),pending=records.get(key+':creation')
    tx.oncomplete=()=>{db.close();resolve([JSON.parse(row.result??'null'),pending.result??null])}
    tx.onabort=()=>reject(tx.error)
  }
}),[key,value])
async function waitFor(check){
  const limit=Date.now()+14000
  while(!await check()){
    if(Date.now()>limit)assert.fail('Timeout: '+check.toString())
    await new Promise(resolve=>setTimeout(resolve,125))
  }
}

try{
  await new Promise((ok,fail)=>server.once('error',fail).listen(0,'127.0.0.1',ok))
  const url='http://127.0.0.1:'+server.address().port+'/'
  const wizard=url+'#/chars/new/cyberpunk-red'
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915}})
  const errors=[]
  async function freshPage(){
    const tab=await context.newPage()
    tab.on('pageerror',err=>errors.push([tab.url(),err.message,err.stack]))
    return tab
  }
  let page=await freshPage()
  const shot=label=>page.screenshot({path:path.join(output,label+'.png')})
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:40});await page.waitForTimeout(420)}
  const first=page.waitForResponse(r=>r.url()===url+'api/chars' && r.ok())
  await page.goto(url+'#/chars')
  await first
  await page.waitForSelector('canvas')
  const restore=async draft=>{
    await storage(page,draft)
    // Each restored draft starts in a new runtime. Do not send a hash change
    // while the preceding character is still finishing its cold start.
    await page.close()
    page=await freshPage()
    const ready=page.waitForResponse(r=>r.url()===url+'api/cyberpunk-red/catalogue' && r.ok(),{timeout:17000})
    await page.goto(wizard)
    await ready
    await page.waitForTimeout(1100)
  }
  async function check(row,partial){
    const draft=structuredClone(row.draft)
    if(partial)draft.name=''
    const label=draft.role+'-'+draft.method+(partial?'-partial':'')
    const before=writes().length
    try {
      await restore(draft)
      await waitForCanvasLabel(page,{x:26,y:400,width:70,height:26},24)
      if(!partial)await waitForPrimaryAction(page,331,880)
      await shot(label+'-finish')
      assert.deepEqual(await storage(page),[draft,null])
      if(partial){
        await tap(203,881)
        assert.equal(page.url(),wizard)
        await tap(331,880)
        assert.equal(page.url(),wizard)
        await tap(282,32)
        await shot(label+'-confirmation')
      }else{
        await tap(203,881)
        await page.waitForURL(url+'#/chars/preview',{timeout:5000})
        await page.waitForTimeout(650)
        await shot(label+'-preview')
        if(row===matrix[0]){
          // Only the canonical wizard route belongs in session history.
          assert.deepEqual(await page.evaluate(()=>history.state),{wizard:'/chars/new/cyberpunk-red'})
          await page.reload()
          await page.waitForURL(wizard,{timeout:17000})
          await page.waitForSelector('canvas')
          await waitForPrimaryAction(page,331,880)
          assert.deepEqual(await storage(page),[draft,null])
          assert.equal(writes().length,before)
          await shot(label+'-recovered')
          await tap(203,881)
          await page.waitForURL(url+'#/chars/preview',{timeout:5000})
          await page.waitForTimeout(650)
        }
        await tap(31,35)
        await page.waitForURL(wizard,{timeout:5000})
        await page.waitForTimeout(620)
        assert.deepEqual(await storage(page),[draft,null])
      }
      assert.equal(writes().length,before)
      const [response]=await Promise.all([
        page.waitForResponse(creationResponse,{timeout:6500}),
        partial?tap(282,520):tap(331,880),
      ])
      assert.equal(response.status(),200)
      const {uuid}=await response.json()
      const body=response.request().postDataJSON()
      assert.equal(body.templateId,3)
      assert.equal(body.sourceVersionId,4)
      assert.deepEqual(normalized(body.data),normalized(partial?row.partial:row.full))
      await page.waitForURL(url+'#/char/'+uuid,{timeout:8000})
      await waitFor(()=>api.requests.includes('GET /char/'+uuid+'/sessions'))
      await page.waitForTimeout(550)
      await shot(label+'-created')
      const sheet=page.url()
      await page.close()
      page=await freshPage()
      const mounted=page.waitForResponse(r=>r.url()===url+'api/char/'+uuid+'/sessions' && r.ok(),{timeout:17000})
      const reread=page.waitForResponse(r=>r.url()===url+'api/char/'+uuid && r.ok(),{timeout:15000})
      await page.goto(sheet,{waitUntil:'domcontentloaded'})
      const stored=await (await reread).json()
      await mounted
      await page.waitForSelector('canvas')
      await page.waitForTimeout(700)
      await shot(label+'-reopened')
      assert.deepEqual(stored.data,body.data)
      assert.deepEqual(await storage(page),[null,null])
      assert.equal(writes().length,before+1)
      assert.deepEqual(errors,[])
      console.log('Verified',label,uuid,body.data.values.economy.cashEb)
    } catch(error) {
      await shot(label+'-failure')
      console.error(label,page.url(),api.requests.slice(-10),errors)
      throw error
    }
  }
  if(process.argv.includes('--life')){
    const draft={...matrix[0].draft,step:1,name:''}
    const answer='П'.repeat(999)+'🌃 Ночной город'
    await restore(draft)
    await waitForCanvasLabel(page,{x:34,y:532,width:80,height:37},15)
    await tap(90,550)
    await page.keyboard.press('Control+a')
    await page.keyboard.insertText(answer)
    await page.keyboard.press('Tab')
    const edited={...draft,life:{...draft.life,culture:answer}}
    await waitFor(async()=> (await storage(page))[0]?.life?.culture===answer)
    assert.deepEqual(await storage(page),[edited,null])
    const catalogueLoaded=page.waitForResponse(r=>r.url()===url+'api/cyberpunk-red/catalogue' && r.ok())
    await page.reload()
    await catalogueLoaded
    await page.waitForSelector('canvas')
    await waitForCanvasLabel(page,{x:34,y:532,width:195,height:37},50)
    await page.waitForTimeout(650)
    await shot('answer')
    await tap(282,32)
    await shot('confirm-answer')
    const [response]=await Promise.all([page.waitForResponse(creationResponse,{timeout:8500}),tap(282,520)])
    assert.equal(response.status(),200)
    assert.equal(response.request().postDataJSON().data.values.lifepath.general.culture,answer)
    assert.equal(writes().length,1)
    assert.deepEqual(errors,[])
    console.log('Long lifepath answer preserved through blur, reload and partial creation')
  }else if(process.argv.includes('--skills')){
    const target=matrix.find(row=>row.draft.method==='complete').draft
    const draft={...target,step:4,skills:{},extraSkills:[],nativeRank:4}
    await restore(draft)
    await waitForCanvasLabel(page,{x:48,y:435,width:162,height:26})
    await page.waitForTimeout(350)
    await shot('native')
    await tap(310,515)
    await waitFor(async()=> (await storage(page))[0]?.nativeRank===5)
    await tap(205,688)
    await tap(109,748)
    await page.keyboard.insertText('Японский')
    await page.waitForTimeout(380)
    await tap(304,806)
    await shot('added')
    await page.mouse.move(222,622)
    await page.mouse.wheel(0,395)
    await page.waitForTimeout(800)
    await tap(169,503)
    await shot('rank')
    const [ranked]=await storage(page)
    assert.equal(ranked.nativeRank,5)
    assert.equal(ranked.extraSkills.length,1)
    assert.equal(ranked.extraSkills[0].name,'Японский')
    assert.equal(ranked.extraSkills[0].rank,3)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1600)
    assert.deepEqual(await storage(page),[ranked,null])
    await tap(64,880)
    await tap(64,880)
    await tap(105,288)
    await shot('change')
    await tap(284,523)
    const [changed]=await storage(page)
    assert.equal(changed.method,'streetrat')
    assert.deepEqual(changed.cart,draft.cart)
    assert.equal(changed.nativeRank,4)
    assert.deepEqual(changed.extraSkills,[])
    await tap(331,880)
    await shot('before-roll')
    await tap(282,32)
    const [response]=await Promise.all([page.waitForResponse(creationResponse,{timeout:8500}),tap(282,520)])
    assert.equal(response.status(),200)
    const {values}=response.request().postDataJSON().data
    assert.deepEqual(values.creation.statRolls,[])
    assert.equal(values.creation.complete,false)
    const minimum=read('shared/content/rules/red.json').profile.statMin
    assert.ok(Object.values(values.stats).length===10 && Object.values(values.stats).every(v=>v===minimum))
    assert.equal(writes().length,1)
    assert.deepEqual(errors,[])
    console.log('Specialization, language, method change and incomplete stats verified')
  }else if(process.argv.includes('--gates')){
    const draft=matrix.find(row=>row.draft.method==='streetrat').draft
    const blocked=Promise.withResolvers()
    const route=url+'api/cyberpunk-red/catalogue'
    catalogueGate=blocked.promise
    await storage(page,draft)
    const loading=page.waitForRequest(route,{timeout:10000})
    await page.goto(wizard)
    await loading
    await page.waitForTimeout(1400)
    try{
      await shot('loading')
      await tap(282,32)
      await tap(282,520)
      await tap(203,881)
      await tap(331,880)
      assert.equal(page.url(),wizard)
      assert.equal(writes().length,0)
      assert.deepEqual(await storage(page),[draft,null])
    }finally{catalogueGate=null;blocked.resolve()}
    await page.waitForTimeout(1200)
    await shot('ready')
    for(const [changes,step] of [[{language:'Streetslang'},1],[{rolls:[]},3],
      [{method:'complete',skills:{}},4],[{cart:[{...draft.cart[0],key:'removed-product',count:1}]},5]]){
      await page.goto(url+'#/chars')
      await page.waitForTimeout(450)
      const broken={...draft,...changes}
      await restore(broken)
      await waitFor(async()=> (await storage(page))[0]?.step===step)
      assert.deepEqual(await storage(page),[{...broken,step},null])
      await shot('blocked-'+step)
      assert.equal(writes().length,0)
    }
    assert.deepEqual(errors,[])
    console.log('Blocked early creation, retained draft and returned to first invalid step')
  }else{
    const sample=process.argv.includes('--sample')
    for(const row of sample?[matrix[0]]:matrix){
      await check(row,false)
      await check(row,true)
    }
    assert.equal(writes().length,sample?2:60)
  }
}finally{
  await browser.close()
  server.closeAllConnections()
  server.close()
}
