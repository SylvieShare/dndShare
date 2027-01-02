// Only local, synthetic session data. Never use an existing browser profile.
import assert from 'node:assert/strict'
import {existsSync,copyFileSync,mkdirSync,mkdtempDisposableSync,readFileSync,writeFileSync} from 'node:fs'
import {dirname,join,resolve} from 'node:path'
import {fileURLToPath} from 'node:url'
import http from 'node:http'
import {once} from 'node:events'
import {chromium,firefox,webkit} from 'playwright'
import {configureOfflineHandbook} from './handbook-offline-smoke.mjs'
import {priorWizardSmoke} from './prior-wizard-smoke.mjs'
import {offlineMap} from './offline-map.mjs'
import {verifyDrawerKeyboard} from './menu-smoke.mjs'
import {sheetKeyboardSmoke} from './sheet-keyboard-smoke.mjs'
import {configureSpellComponents,spellComponentsSmoke} from './spell-components-smoke.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {browserHost} from '../../scripts/release/browser-host.mjs'
import {firstSheetFrame} from './sheet-art-smoke.mjs'
import {waitForShell} from '../../scripts/release/switch-engines.mjs'
import {inspectShell} from '../../scripts/release/preview-check.mjs'
import {waitForVampireTabs} from './vampire-smoke.mjs'
import {profileRecords,waitForSavedSheet} from './profile-boundary-smoke.mjs'

import {routeSamples,composeSamples} from '../parity/route-samples.mjs'

const engines={chromium,firefox,webkit}
const restart=process.argv.includes('--restart')
const wizard=process.argv.includes('--wizard-import')
const input=process.argv.includes('--v20-input')
const sheetKeys=process.argv.includes('--sheet-keyboard')
const components=process.argv.includes('--spell-components')
assert.ok([restart,wizard,input,sheetKeys,components].filter(Boolean).length<=1,'Run each scenario in a fresh profile')
const names=process.argv.slice(2).filter(value=>!['--restart','--wizard-import','--v20-input','--sheet-keyboard','--spell-components'].includes(value))
assert.ok(names.length && names.every(name=>Object.hasOwn(engines,name)))
const dist=resolve(process.env.DND_TEST_COMPOSE_DIST)
const output=resolve(process.env.DND_COMPOSE_OUTPUT)
const bundle=readFileSync(join(dist,'compose.html'),'utf8').match(/src="\/(static\/compose-[a-f0-9]{24})\/start.js"/)[1]
const standalone=dist===join(dirname(dist),'standalone')
assert.ok(standalone || dist===join(dirname(dist),'split'))
const client=standalone?'standalone':'split'
const domain=standalone?'dndshare.ru':'new.dndshare.ru'
if(standalone){
  for(const name of ['index.html','legacy.html'])assert.ok(!existsSync(join(dist,name)),name)
  assert.match(readFileSync(join(dist,'compose.html'),'utf8'),/data-alternate=""/)
}
const host=await browserHost(fileURLToPath(new URL('../..',import.meta.url)),dirname(dist),600,{standalone})
try{for(const name of names){
  const dir=join(output,standalone?'standalone':'',input?name+'-input':wizard?name+'-wizard':
    restart?name+'-restart':sheetKeys?name+'-sheet-keyboard':components?name+'-spell-components':name)
  mkdirSync(dir,{recursive:true})
  const api=fixtureApi(true,{configure:components?configureSpellComponents:configureOfflineHandbook})
  const downloads=[],assetFailures=[],blocked=[]
  let phase='startup'
  const server=http.createServer((req,res)=>{
    // Firefox can take the worker online even while the document is offline.
    // The local server must not supply a fallback shell or any missing data.
    if(phase==='offline'){
      blocked.push(req.method+' '+req.url)
      req.socket.destroy()
      return
    }
    if(req.url.startsWith('/api/'))return api.handle(req,res)
    res.once('finish',()=>{
      if(res.statusCode>=400)assetFailures.push({path:req.url,status:res.statusCode})
    })
    res.once('close',()=>{
      if(!res.writableFinished)assetFailures.push({path:req.url,status:'aborted'})
    })
    if(phase==='startup' && req.url==='/dnd-worker.js')phase='worker'
    if(/\/[a-f0-9]+\.wasm$/.test(req.url)){
      const sample={file:req.url.split('/').pop(),phase,bytes:0}
      downloads.push(sample)
      const write=res.write
      res.write=function(data,...args){sample.bytes+=data.length;return write.call(this,data,...args)}
    }
    if(standalone && req.url.startsWith('/static/')){
      const path=new URL(req.url,'http://127.0.0.1').pathname
      if(!path.startsWith('/'+bundle+'/') || !existsSync(join(dist,path))){
        assetFailures.push({path,status:'outside standalone bundle'})
        res.writeHead(404).end()
        return
      }
    }
    host.serve(req,res,client,domain)
  })
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  const report={name,client,bundle,restart,wizard,passed:false,errors:[],warnings:[],pages:[],downloads,assetFailures,blocked,failed:[]}
  let browser,page,ctx,profile
  try{
    if(standalone){
      report.routes=[]
      const html=readFileSync(join(dist,'compose.html'),'utf8')
      for(const path of new Set([...routeSamples,...composeSamples])){
        const response=await fetch(origin+path,{redirect:'error'})
        assert.equal(response.status,200,path)
        assert.equal(await response.text(),html,path)
        report.routes.push(path)
      }
    }
    const options={locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers:'allow'}
    if(restart){
      // Measure storage on the same volume as the requested report.
      profile=mkdtempDisposableSync(join(dir,'profile-'))
      ctx=await engines[name].launchPersistentContext(profile.path,{...options,headless:true})
    }else{
      browser=await engines[name].launch({headless:true})
      ctx=await browser.newContext(options)
    }
    report.version=ctx.browser().version()
    const handbookRequests=[],offlineRequests=[]
    const open=async(route,label)=>{
      page=await ctx.newPage()
      if(phase==='offline')page.on('request',r=>{
        const path=new URL(r.url()).pathname
        if(phase==='offline' && path.startsWith('/api/'))offlineRequests.push(r.method()+' '+path)
        if(/^\/api\/(?:items|item-types|suggest|content-sources|handbook)(?:\/|$)/.test(path))
          handbookRequests.push({label,path})
      })
      page.on('requestfailed',r=>report.failed.push({label,path:new URL(r.url()).pathname,reason:r.failure()?.errorText}))
      page.on('pageerror',e=>report.errors.push(e.message.slice(0,320)))
      page.on('console',e=>{if(['warning','error'].includes(e.type()))report.warnings.push(e.text().slice(0,220))})
      const start=Date.now()
      const response=await page.goto(origin+route,{waitUntil:'domcontentloaded',timeout:35000})
      assert.equal(response.status(),200)
      await page.waitForSelector('canvas',{timeout:24000})
      if(standalone)assert.equal(await page.evaluate(()=>window.dndLegacyPage('/chars')),'')
      await page.waitForSelector('#dnd-loading',{state:'detached',timeout:15000})
      if(route==='/char/hero'){
        const offline=label.endsWith('-offline')
        const frame=await firstSheetFrame(page,dir,offline?'offline':'sheet',offline?48:0)
        report[label]=frame
        // The loopback catalogue provides all six icons without network delay.
        // Capture the first body before retrying any other artwork.
        assert.ok(frame.dictionaryIcons.every(n=>n>20),
          label+' first frame must include all visible stat icons: '+frame.dictionaryIcons)
        copyFileSync(join(dir,'sheet-art-'+(offline?'offline':'sheet')+'.png'),join(dir,label+'-first.png'))
        let settled=frame
        const appeared=Date.now()
        while(settled.missing.length && Date.now()-appeared<3500){
          await page.waitForTimeout(120)
          settled=await firstSheetFrame(page,dir,offline?'offline':'sheet',offline?48:0)
        }
        frame.settleMs=Date.now()-appeared
        assert.deepEqual(settled.missing,[])
      }else if(route==='/char/night'){
        await waitForVampireTabs(page,label.endsWith('-offline')?48:0,true)
      }else await page.waitForTimeout(2100)
      const stats=await page.evaluate(()=>({
        url:location.pathname+location.hash,worker:'serviceWorker' in navigator,
        controller:navigator.serviceWorker?.controller?.scriptURL,online:navigator.onLine,
        wasm:performance.getEntriesByType('resource').filter(r=>r.name.endsWith('.wasm')).map(r=>r.name.split('/').pop()),
      }))
      if(phase==='offline'){
        assert.equal(stats.controller,origin+'/dnd-worker.js',label+' has no active release controller')
        assert.equal(stats.online,false,label+' did not start offline')
      }
      report.pages.push({label,ms:Date.now()-start,...stats})
      await page.screenshot({path:join(dir,label+'.png')})
    }
    if(input){
      const {checkV20Input}=await import('./v20-browser-input.mjs')
      await checkV20Input(browser,origin,dir,report)
      assert.ok(!api.requests.some(r=>/^(PUT|POST|DELETE|PATCH) \/chars?\b/.test(r)))
      report.passed=true
      continue
    }
    if(wizard){
      await open('/','signed-in')
      const capture=async (label,delay=600)=>{
        await page.waitForTimeout(delay)
        await page.screenshot({path:join(dir,label+'.png')})
      }
      await priorWizardSmoke(page,origin+'/',capture,api.requests)
      assert.deepEqual(report.errors,[])
      report.passed=true
      continue
    }
    if(sheetKeys){
      await open('/char/hero','sheet-keyboard')
      await sheetKeyboardSmoke(page,label=>page.screenshot({path:join(dir,label+'.png')}))
      assert.deepEqual(report.errors,[])
      assert.ok(!api.requests.some(r=>/^(PUT|POST|DELETE|PATCH) \/char\//.test(r)))
      report.passed=true
      continue
    }
    if(components){
      page=await ctx.newPage()
      page.on('pageerror',error=>report.errors.push(error.message))
      await spellComponentsSmoke(page,origin,label=>page.screenshot({path:join(dir,label+'.png')}),
        api.requests,{direct:true})
      await waitForShell(page,'active',bundle)
      assert.deepEqual(report.errors,[])
      report.passed=true
      continue
    }
    await open('/char/hero','online')
    assert.ok(api.requests.includes('GET /char/hero'))
    const saved=await profileRecords(page)
    assert.equal(saved.profile.user.id,7)
    assert.ok(saved.keys.includes('account:7:sheet:hero'))
    await page.mouse.click(154,178)
    await page.waitForURL(origin+'/#/char/hero?tab=spells',{timeout:8500})
    await page.waitForTimeout(1100)
    await page.screenshot({path:join(dir,'spells.png')})
    await waitForShell(page,'active',bundle)
    const paths=await page.evaluate(async key=>(await (await caches.open(key)).keys()).map(r=>new URL(r.url).pathname),'dndshare-shell-'+bundle)
    report.cached=inspectShell(paths,bundle)
    await page.close()
    const effect='/handbook/item/190?sourceVersionId=1'
    const card=async offline=>({
      edition:await page.screenshot({clip:{x:108,y:5,width:228,height:54}}),
      // Account for the 48px connectivity banner, keeping the title, localized
      // option label and rich description in the same comparison rectangle.
      body:await page.screenshot({clip:{x:0,y:68+(offline?48:0),width:390,height:238}}),
    })
    await open(effect,'effect-online')
    const reference=await card(false)
    assert.ok((await profileRecords(page)).keys.includes('account:7:library:1'))
    await page.close()
    await open('/handbook/item/191?sourceVersionId=1','effect-control')
    assert.ok(!(await card(false)).body.equals(reference.body),'two different cards rendered identically')
    await page.close()
    const dictionary='/handbook/dictionary/1/24?sourceVersionId=1'
    await open(dictionary,'dictionary-online')
    const word=await card(false)
    assert.ok(!word.body.equals(reference.body),'the dictionary must render its own record')
    const dictionaryArt=Array.from({length:7},(_,i)=>'account:7:art:v1:d:/api/storage/images/'+(9200+i))
    const cachedKeys=(await profileRecords(page)).keys
    assert.deepEqual(dictionaryArt.filter(key=>!cachedKeys.includes(key)),[],'missing dictionary art before disconnect')
    await page.close()
    await open('/char/night','v20')
    assert.ok((await profileRecords(page)).keys.includes('account:7:sheet:night'))
    await page.close()
    phase='offline'
    const onlineReads=api.requests.length
    await ctx.setOffline(true)
    await open('/rules/dnd5e/2014/basics','rules-offline')
    await page.close()
    await open('/char/hero','sheet-offline')
    assert.ok((await profileRecords(page)).keys.includes('account:7:sheet:hero'))
    await page.close()
    await open('/char/night','v20-offline')
    await page.mouse.click(282,547,{delay:75})
    report.before=await waitForSavedSheet(page,7,'night',1,1)
    await page.screenshot({path:join(dir,'offline-pending.png')})
    await page.close()
    if(restart){
      await ctx.close()
      ctx=await engines[name].launchPersistentContext(profile.path,{...options,headless:true,offline:true})
      await open('/char/hero','restart-offline')
      const restoredKeys=(await profileRecords(page)).keys
      assert.deepEqual(dictionaryArt.filter(key=>!restoredKeys.includes(key)),[])
      await page.close()
    }
    await open(effect,'effect-restored')
    const restored=await card(true)
    assert.ok(reference.edition.equals(restored.edition),'offline handbook edition changed')
    assert.ok(reference.body.equals(restored.body),'offline effect title, option or description changed')
    await verifyDrawerKeyboard(page,async(label,delay=650)=>{
      await page.waitForTimeout(delay)
      await page.screenshot({path:join(dir,'offline-'+label+'.png')})
    })
    report.offlineDrawer=true
    await page.close()
    await open(dictionary,'dictionary-restored')
    const offlineWord=await card(true)
    assert.ok(word.edition.equals(offlineWord.edition) && word.body.equals(offlineWord.body),
      'offline dictionary title or content changed')
    await page.close()
    await open('/handbook/objects/15?sourceVersionId=1','collection-restored')
    await page.mouse.click(100,205,{delay:70})
    await page.waitForURL(u=>/(?:[?&])item=190(?:&|$)/.test(u.hash),{timeout:8000})
    await page.waitForTimeout(1100)
    await page.screenshot({path:join(dir,'collection-selection.png')})
    assert.ok((await card(true)).body.equals(reference.body),'selection must open the cached effect from the list')
    report.handbookRequests=handbookRequests
    assert.deepEqual(handbookRequests.filter(r=>r.label.endsWith('-restored')),[],
      'the downloaded handbook must not attempt API reads while offline')
    await page.close()
    await open('/char/night','restored-offline')
    report.restored=await waitForSavedSheet(page,7,'night',1,1)
    assert.deepEqual(report.restored.draft.edits,report.before.draft.edits)
    assert.equal(api.requests.length,onlineReads,'Offline mode reached the API')
    assert.equal(report.before.draft.sending,null,'offline edits should not enter the in-flight state')
    assert.equal(report.restored.draft.sending,null)
    report.offlineRequests=offlineRequests
    assert.deepEqual(blocked.filter(row=>row.includes(' /static/')),[],'Missing offline assets')
    assert.deepEqual(blocked.filter(row=>row.includes(' /api/')&&row!=='GET /api/user/checkAuth'),[],
      'Offline worker attempted private API traffic')
    assert.deepEqual(offlineRequests.filter(call=>call!=='GET /api/user/checkAuth'),[],
      'an offline session must not probe other endpoints or retry writes')
    phase='reconnect'
    await page.evaluate(()=>{window.addEventListener('online',()=>window.observedOnline=true,{once:true})})
    const reconnectAt=Date.now()
    const delivery=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===origin+'/api/char/night/data',{timeout:75000})
    await ctx.setOffline(false)
    const receipt=await delivery
    report.onlineEvent=await page.evaluate(()=>!!window.observedOnline)
    report.deliveryMs=Date.now()-reconnectAt
    assert.ok(report.deliveryMs<15000,'a recently restored outbox should recover even without the online event')
    assert.ok(receipt.ok())
    assert.equal(receipt.request().postDataJSON().mutationId,report.before.draft.edits[0].id)
    assert.equal(api.requests[onlineReads],'GET /user/checkAuth','verify the owner before retrying')
    await page.waitForTimeout(900)
    await page.screenshot({path:join(dir,'reconnected.png')})
    const result=await (await page.request.get(origin+'/api/char/night')).json()
    report.after=await waitForSavedSheet(page,7,'night',2,0)
    assert.equal(result.data.values.health?.[0],'bashing')
    assert.equal(result.version,2)
    assert.equal(report.after.queue?.length??0,0)
    assert.equal(report.after.draft.sending,null)
    await page.close()
    phase='map'
    page=await ctx.newPage()
    page.on('pageerror',e=>report.errors.push(e.message.slice(0,320)))
    report.mapDeliveryMs=await offlineMap(page,origin+'/',api.requests)
    assert.ok(report.mapDeliveryMs<15000,'map confirmation must not wait for the full idle interval')
    await page.screenshot({path:join(dir,'map-reconnected.png')})
    report.mapSaves=api.requests.filter(row=>row==='PATCH /maps/library').length
    assert.equal(report.mapSaves,1)
    const startup=downloads.filter(d=>d.phase==='startup')
    assert.deepEqual(startup.map(d=>d.file).sort(),paths.filter(p=>/\/[a-f0-9]+\.wasm$/.test(p)).map(p=>p.split('/').pop()).sort(),
      'Each executable Wasm must be transferred once before worker installation')
    assert.ok(startup.length>0 && startup.every(d=>d.bytes>0))
    assert.ok(!downloads.some(d=>d.phase==='offline'))
    report.startupBytes=startup.reduce((n,d)=>n+d.bytes,0)
    assert.equal(api.requests.filter(r=>r==='PATCH /char/night/data').length,1)
    assert.deepEqual(report.errors,[])
    report.passed=true
  }catch(error){
    process.exitCode=1
    report.failure=error.message.slice(0,420)
    if(page&&!page.isClosed())await page.screenshot({path:join(dir,'failure.png'),timeout:4000}).catch(()=>{})
  }finally{
    if(standalone && assetFailures.length){
      report.passed=false
      report.failure??='Unexpected standalone assets: '+JSON.stringify(assetFailures.slice(0,3))
      process.exitCode=1
    }
    report.requests=api.requests
    writeFileSync(join(dir,'report.json'),JSON.stringify(report,null,2))
    console.log(name,report.version,report.failure||'passed',report.errors.slice(0,3),report.warnings.slice(-3))
    try{
      if(browser)await browser.close()
      else await ctx?.close()
    }finally{
      server.closeAllConnections()
      server.close()
      profile?.remove()
    }
  }
}}finally{await host.close()}
