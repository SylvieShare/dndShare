// Exercise the two release entry points on separate loopback origins with a fixture API.
import fs from 'node:fs'
import path from 'node:path'
import http from 'node:http'
import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
import {fileURLToPath} from 'node:url'
import {verifyAboutLegacyLink,verifyLegacyLink} from '../../compose/scripts/menu-smoke.mjs'
import {textureSmoke} from '../../compose/scripts/texture-smoke.mjs'
import {fixtureApi} from '../../compose/scripts/fixture-api.mjs'
import {stageWebClient} from './web-client.mjs'
import {offlineEngines,waitingRelease,rollbackEngines,waitForShell,activateWaiting} from './switch-engines.mjs'
import {browserHost} from './browser-host.mjs'
import {seedPriorQueue,recoverySmoke} from '../../compose/scripts/recovery-smoke.mjs'
import {interruptSheetEdit,expiredDraftRollback} from './switch-draft.mjs'
import {recoverGuestChoices,recoverMasterWorkspace} from './switch-preferences.mjs'
import {recoverVueSnapshot} from './switch-snapshots.mjs'
import {recoverVueWizards} from './switch-wizards.mjs'
import {recoverVueEdit} from './switch-prior.mjs'
import {beforeVueImport} from './switch-before-import.mjs'

const root = fileURLToPath(new URL('../../', import.meta.url))
const {chromium} = createRequire(path.join(root,'compose/scripts/package.json'))('playwright')
const vue = path.resolve(process.argv[2] || path.join(root,'frontend/target/dist'))
const compose = path.resolve(process.argv[3] || path.join(root,'compose/shared/build/dist/wasmJs/productionExecutable'))
const base = path.join(root,'build','web-switch')
fs.mkdirSync(base,{recursive:true})
const output = fs.mkdtempSync(path.join(base,'run-'))
let api = fixtureApi(false)
const releases = {}
const source = fs.readFileSync(path.join(vue, 'index.html'))
for (const client of ['vue','split','primary']) {
  const assets = path.join(output,client)
  fs.cpSync(vue,assets,{recursive:true})
  releases[client]=stageWebClient({client,assets,compose})
  console.log(releases[client])
}
assert.deepEqual(source,fs.readFileSync(path.join(output,'vue/index.html')))
// The release archive contains immutable static files only.
const prefix = releases.split.prefix
fs.cpSync(path.join(output,'split',prefix),path.join(output,'retained',prefix),{recursive:true})
const standalone=path.join(output,'standalone')
fs.mkdirSync(standalone)
const next=stageWebClient({client:'standalone',assets:standalone,compose})
assert.deepEqual(source,fs.readFileSync(path.join(output,'primary/legacy.html')))
assert.ok(!fs.existsSync(path.join(output,'primary/index.html')))
const primaryPrefix=releases.primary.prefix
assert.equal(new Set([prefix,primaryPrefix,next.prefix]).size,3)
fs.cpSync(path.join(output,'primary',primaryPrefix),path.join(output,'retained',primaryPrefix),{recursive:true})
assert.ok(!fs.existsSync(path.join(standalone,'index.html')))
assert.notEqual(next.prefix,prefix)
fs.cpSync(path.join(standalone,next.prefix),path.join(output,'retained',next.prefix),{recursive:true})
const host=await browserHost(root,output,600)
let active = 'vue'
const bootRequests=[]
const server=http.createServer((req,res)=>{
  if(req.url.startsWith('/api/'))return api.handle(req,res)
  const domain=req.headers.host.startsWith('127.0.0.1:')?'new.dndshare.ru':'dndshare.ru'
  if(domain==='new.dndshare.ru' && req.url.startsWith('/'+prefix+'/') && /^[a-f0-9]+\.wasm$/.test(req.url.split('/').pop()))
    bootRequests.push(req.url)
  host.serve(req,res,active,domain)
})
const legacyServer=http.createServer((req,res)=>{
  if(req.url.startsWith('/api/'))return api.handle(req,res)
  host.serve(req,res,active,'legacy.dndshare.ru')
})
let browser
try {
  await new Promise((resolve,reject)=>legacyServer.once('error',reject).listen(0,'127.0.0.1',resolve))
  await new Promise((resolve,reject)=>server.once('error',reject).listen(0,'127.0.0.1',resolve))
  const origin='http://127.0.0.1:'+server.address().port
  browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM || undefined})
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:412,height:915}})
  const page=await context.newPage()
  const errors=[]
  page.setDefaultTimeout(15000)
  page.on('pageerror',e=>errors.push(e.message))
  page.on('response', r=>{
    const route = new URL(r.url()).pathname
    if (r.status()>=400 && !route.startsWith('/api/') && route!=='/favicon.ico') errors.push(route)
  })
  async function check(url, selector, name) {
    await page.goto(origin+url)
    try { await page.locator(selector).first().waitFor({state:'visible'}) }
    catch (failure) {
      console.error(errors,await page.evaluate(()=>[document.body.innerText,location.href,document.baseURI,typeof window.dndSheet,typeof window.dndDecodeBasis]))
      throw failure
    }
    await page.waitForTimeout(1000)
    await page.screenshot({path:path.join(output,name+'.png')})
    if (selector === '#dnd-root canvas') {
      assert.equal(await page.locator('#app').count(),0)
    } else {
      assert.equal(await page.locator('#dnd-root').count(),0)
    }
  }
  // Use two real database names with a synthetic record outside all account prefixes.
  async function draft(write,target=page) {
    return target.evaluate(async write=>{
      const result=[]
      for(const name of ['dndshare-local','dndshare-compose']){
        result.push(await new Promise((resolve,reject)=>{
          const request=indexedDB.open(name,1)
          request.onupgradeneeded=()=>request.result.createObjectStore('records')
          request.onerror=()=>reject(request.error)
          request.onsuccess=()=>{
            const db=request.result
            const tx=db.transaction('records',write?'readwrite':'readonly')
            const store=tx.objectStore('records')
            if(write)store.put('offline:'+name,'release-probe')
            const row=store.get('release-probe')
            tx.oncomplete=()=>{db.close();resolve(row.result)}
            tx.onabort=()=>{db.close();reject(tx.error)}
          }
        }))
      }
      return result
    },write)
  }
  active='standalone'
  const standaloneMenu=await browser.newPage({viewport:{width:390,height:915}})
  try {
    await standaloneMenu.goto(origin+'/handbook')
    await standaloneMenu.locator('#dnd-root canvas').first().waitFor({state:'visible'})
    await verifyAboutLegacyLink(standaloneMenu,null)
  } finally {await standaloneMenu.close()}
  active='vue'
  await check('/','.home-hero','vue')
  const originalDrafts=await draft(true)
  assert.deepEqual(originalDrafts,['offline:dndshare-local','offline:dndshare-compose'])
  await page.evaluate(async()=>{
    const keep=await caches.open('fixture-unrelated')
    await keep.put('/proof',new Response('preserved'))
  })
  active='split'
  const main=await browser.newPage()
  await main.goto(origin.replace('127.0.0.1','localhost')+'/handbook')
  await main.locator('.hb-landing').waitFor({state:'visible'})
  assert.equal(await main.locator('#dnd-root').count(),0)
  const mainDrafts=await draft(true,main)
  const mainOrigin=new URL(main.url()).origin
  const alternateOrigin='http://127.0.0.1:'+legacyServer.address().port
  // Same main origin before, during and after the migration. Never visit a live site.
  active='primary'
  main.on('pageerror',e=>errors.push(e.message))
  await main.goto(mainOrigin+'/handbook')
  await main.locator('#dnd-root canvas').first().waitFor({state:'visible'})
  await main.waitForFunction(()=>navigator.serviceWorker.controller!==null,undefined,{timeout:45000})
  assert.deepEqual(await draft(false,main),mainDrafts)
  const expected='https://legacy.dndshare.ru'
  assert.equal(await main.locator('#dnd-root').getAttribute('data-alternate'),expected)
  const links=await main.evaluate(()=>[
    '/char/hero?tab=magic&session=table','/maps/editor/map1','/handbook/dictionary/4/12',
    '/handbook/objects/5?q=spell','/handbook/item/54?sourceVersionId=1','//untrusted.test','/chars/new/dnd5e',
  ].map(path=>window.dndLegacyPage(path)))
  assert.deepEqual(links,[
    '/char/hero?tab=magic&session=table','/maps/editor?id=map1','/handbook/dictionary?type=4&item=12',
    '/handbook/objects?q=spell&type=5','/handbook/objects?sourceVersionId=1&item=54','/','/chars/new?system=dnd5e',
  ].map(path=>expected+path))
  const menu=await browser.newPage({viewport:{width:390,height:915}})
  try {
    await menu.goto(mainOrigin+'/handbook')
    await menu.locator('#dnd-root canvas').first().waitFor({state:'visible'})
    await menu.waitForTimeout(1400)
    await menu.mouse.click(32,34)
    await menu.waitForTimeout(600)
    await menu.screenshot({path:path.join(output,'primary-menu.png')})
    await verifyLegacyLink(menu,expected+'/handbook',false)
    await verifyAboutLegacyLink(menu,expected+'/')
  } finally {await menu.close()}
  const legacy=await browser.newPage()
  const unsupportedPrimary=await browser.newPage()
  try {
    await legacy.goto(alternateOrigin+'/handbook')
    await legacy.locator('.hb-landing').waitFor({state:'visible'})
    assert.equal(await legacy.locator('#dnd-root').count(),0)
    assert.match(await (await legacy.request.get(alternateOrigin+'/dnd-worker.js')).text(),/registration.unregister/)
    await unsupportedPrimary.addInitScript(()=>{window.WebAssembly.validate=()=>false})
    await unsupportedPrimary.goto(mainOrigin+'/#/char/example?tab=magic&session=table')
    const link=unsupportedPrimary.getByRole('link',{name:'Открыть прежнюю версию'})
    await link.waitFor({state:'visible'})
    assert.equal(await link.getAttribute('href'),expected+'/char/example?tab=magic&session=table')
    assert.equal(await unsupportedPrimary.locator('canvas').count(),0)
    await unsupportedPrimary.goto(mainOrigin+'/handbook/item/54?sourceVersionId=1')
    await unsupportedPrimary.waitForFunction(()=>document.querySelector('a')?.href.endsWith('sourceVersionId=1&item=54&type=3'))
    assert.equal(await link.getAttribute('href'),expected+'/handbook/objects?sourceVersionId=1&item=54&type=3')
    await main.screenshot({path:path.join(output,'primary.png')})
    await legacy.screenshot({path:path.join(output,'legacy.png')})
  } finally {await legacy.close();await unsupportedPrimary.close()}
  await main.context().setOffline(true)
  try {
    await main.goto(mainOrigin+'/char/example')
    await main.locator('#dnd-root canvas').first().waitFor({state:'visible'})
    assert.equal(await main.locator('#dnd-root').getAttribute('data-alternate'),expected)
  } finally {await main.context().setOffline(false)}
  active='split'
  await main.evaluate(async()=>{await (await navigator.serviceWorker.ready).update()})
  await waitForShell(main,'retired')
  await main.goto(mainOrigin+'/handbook')
  await main.locator('.hb-landing').waitFor({state:'visible'})
  assert.equal((await main.request.get(mainOrigin+'/'+primaryPrefix+'/start.js')).status(),200)
  assert.deepEqual(await draft(false,main),mainDrafts)
  await main.close()
  console.log('Main switched to Compose with separate legacy origin, offline navigation and rollback to split OK')
  const wasmLoad = page.waitForResponse(r=>r.url().endsWith('.wasm') && r.headers()['content-type']==='application/wasm')
  await check('/','#dnd-root canvas','compose')
  assert.equal((await wasmLoad).headers()['content-encoding'],'br')
  const expectedWasm=fs.readdirSync(path.join(output,'split',prefix)).filter(name=>/^[a-f0-9]+\.wasm$/.test(name))
  assert.equal(expectedWasm.length,2)
  assert.deepEqual(bootRequests.slice().sort(),expectedWasm.map(name=>'/'+prefix+'/'+name).sort())
  console.log('Both startup Wasm files fetched once with Brotli')
  await check('/handbook','#dnd-root canvas','direct')
  const search=page.waitForRequest(req=>{const url=new URL(req.url());return url.pathname==='/api/items/search'&&url.searchParams.get('q')==='Огонь'&&url.searchParams.get('typeId')==='5'&&url.searchParams.get('sourceVersionId')==='2'})
  await check('/handbook/objects?type=5&q='+encodeURIComponent('Огонь')+'&sourceVersionId=2','#dnd-root canvas','query')
  await search
  assert.deepEqual(source,fs.readFileSync(path.join(output,'split','index.html')))
  const fallback = await browser.newPage()
  try {
    await fallback.addInitScript(() => { window.WebAssembly.validate = () => false })
    await fallback.goto(origin+'/char/example?tab=magic&session=table#note')
    await fallback.locator('a[href^="https://dndshare.ru/"]').waitFor({state:'visible', timeout:15000})
    assert.equal(await fallback.locator('a').first().getAttribute('href'),'https://dndshare.ru/char/example?tab=magic&session=table#note')
    assert.equal(await fallback.locator('canvas').count(),0)
  } finally { await fallback.close() }
  const rules = page.waitForResponse(r=>r.url().endsWith('/files/rules-2014.json') && r.ok())
  await check('/#/rules/dnd5e/2014/basics','#dnd-root canvas','article')
  await rules
  // Test actual texture decoding through the staged base path. The preview
  // index.html is not the entry point when Compose is served on the preview host.
  assert.equal(await page.evaluate(()=>typeof window.dndDecodeBasis),'function','Missing Basis Universal bridge')
  assert.equal(await page.evaluate(()=>typeof window.BASIS),'undefined','Transcoder loaded before maps')
  api=fixtureApi(true)
  const textureRequests=[]
  page.on('response',response=>{
    const route=new URL(response.url()).pathname
    if(route.includes('/basis_transcoder.'))textureRequests.push([route,response.status()])
  })
  await textureSmoke(page,origin+'/',async (name,delay=850)=>{
    await page.waitForTimeout(delay)
    await page.screenshot({path:path.join(output,name+'.png')})
  },api.requests)
  assert.ok(textureRequests.some(([file,status])=>file.endsWith('/basis_transcoder.wasm') && status===200))
  assert.ok(textureRequests.every(([file,status])=>file.startsWith('/static/compose-') && status===200))
  await page.waitForFunction(()=>navigator.serviceWorker.controller!==null,undefined,{timeout:45000})
  async function checkEngine(){
    const result=await page.evaluate(async()=>JSON.parse(await window.dndSheet(JSON.stringify({version:1,system:'DND5',values:{},entries:{}}))))
    assert.equal(result.version,1,JSON.stringify(result))
  }
  await checkEngine()
  assert.deepEqual(await draft(false),originalDrafts)
  const cached=await page.evaluate(async()=>{
    const keys=(await caches.keys()).filter(k=>k.startsWith('dndshare-shell-'))
    const paths=await Promise.all(keys.map(async key=>(await (await caches.open(key)).keys()).map(q=>new URL(q.url).pathname)))
    return {keys,paths:paths.flat()}
  })
  assert.deepEqual(cached.keys,['dndshare-shell-'+prefix])
  assert.ok(cached.paths.includes('/index.html')&&cached.paths.includes('/'+prefix+'/sheet.wasm'))
  assert.ok(cached.paths.every(name=>name==='/index.html'||name.startsWith('/'+prefix+'/')))
  await page.context().setOffline(true)
  try {
    await page.goto(origin+'/char/example')
    await page.waitForFunction(()=>typeof window.dndSheet==='function')
    await checkEngine()
  } finally { await page.context().setOffline(false) }
  // A second version must not evict the cache used by the currently open page.
  active='standalone'
  const unsupported=await browser.newPage()
  try {
    await unsupported.addInitScript(()=>{window.WebAssembly.validate=()=>false})
    await unsupported.goto(origin+'/char/example?tab=magic')
    await unsupported.getByRole('button',{name:'Повторить'}).waitFor()
    assert.equal(await unsupported.locator('a').count(),0)
    assert.equal(await unsupported.evaluate(()=>window.dndLegacyPage('/chars')),'')
  } finally {await unsupported.close()}
  const other=await context.newPage()
  other.on('pageerror',e=>errors.push(e.message))
  await other.goto(origin+'/rules/dnd5e/2014/basics')
  await other.locator('#dnd-root canvas').first().waitFor({state:'visible'})
  assert.equal(await other.locator('#dnd-root').getAttribute('data-alternate'),'')
  assert.equal(await other.evaluate(()=>document.baseURI),origin+'/'+next.prefix+'/')
  await waitingRelease(other,next.prefix)
  const versions=await other.evaluate(()=>caches.keys())
  assert.ok(versions.includes('dndshare-shell-'+next.prefix))
  assert.ok(versions.includes('dndshare-shell-'+prefix))
  await checkEngine()
  await offlineEngines(context,output,[[page,'split',prefix],[other,'standalone',next.prefix]])
  await activateWaiting(context,next.prefix,()=>Promise.all([other.close(),page.goto('about:blank')]))
  await check('/handbook','#dnd-root canvas','independent')
  await waitForShell(page,'active',next.prefix)
  assert.deepEqual(await draft(false),originalDrafts)
  console.log('Compose-only upgrade retained old tab until close, then activated',next.prefix)
  const signedIn=api
  const edit=await interruptSheetEdit(page,origin)
  active='vue'
  const retained=await page.request.get(origin+'/'+prefix+'/start.js')
  assert.equal(retained.status(),200)
  assert.match(retained.headers()['cache-control'],/immutable/)
  assert.deepEqual(await retained.body(),fs.readFileSync(path.join(output,'split',prefix,'start.js')))
  assert.equal((await page.request.get(origin+'/'+prefix+'/missing.js')).status(),404)
  const retired=await page.request.get(origin+'/dnd-worker.js')
  assert.equal(retired.status(),200)
  assert.equal(retired.headers()['cache-control'],'no-cache')
  assert.match(await retired.text(),/registration\.unregister/)
  await page.evaluate(async()=>{
    const current=await navigator.serviceWorker.getRegistration()
    if(current)await current.update()
  })
  await waitForShell(page,'retired')
  // Finish the authenticated document before switching the fixture to a guest.
  // An unrelated late 401 would instead exercise the sealed-draft path below.
  await page.goto('about:blank')
  api=fixtureApi(false)
  await check('/','.home-hero','rollback')
  assert.deepEqual(await draft(false),originalDrafts)
  assert.equal(await page.evaluate(async()=>await (await caches.match('/proof')).text()),'preserved')
  console.log('Retired worker, preserved both IndexedDB stores, unrelated cache and retained tab assets')
  await edit.pending()
  api=signedIn
  const prior=await seedPriorQueue(page)
  active='split'
  await edit.resume()
  console.log('Replayed one identical edit after rollback and re-entry. Server version 4 → 5.')
  assert.ok(!api.requests.includes('PATCH /char/hero/data'))
  await recoverySmoke(page,origin+'/',async(name,delay=850)=>{
    await page.waitForTimeout(delay)
    await page.screenshot({path:path.join(output,name+'.png')})
  },api.requests,prior)
  const recovered=await (await page.request.get(origin+'/api/char/hero')).json()
  assert.equal(recovered.version,JSON.parse(prior.record).version+1)
  assert.equal(recovered.data.values.notes,'test legacy note')
  console.log('Recovered the selected Vue queue only, kept the source and confirmed one server edit')
  await context.close()
  await expiredDraftRollback(browser,origin,next.prefix,(mode,fixture)=>{active=mode;api=fixture})
  api=fixtureApi(true)
  await rollbackEngines(browser,origin,output,next.prefix,prefix,mode=>{active=mode})
  api=fixtureApi(true)
  active='split'
  await recoverVueEdit(browser,mainOrigin,output,api.requests,mode=>{active=mode})
  api=fixtureApi(true)
  const receiptDir=path.join(output,'lost-vue-receipt')
  fs.mkdirSync(receiptDir)
  await recoverVueEdit(browser,mainOrigin,receiptDir,api.requests,mode=>{active=mode},true)
  api=fixtureApi(true)
  await recoverVueWizards(browser,mainOrigin,output,api.requests,mode=>{active=mode})
  let identity
  api=fixtureApi(true,{configure:data=>{identity=data.user}})
  const archiveDir=path.join(output,'before-import')
  fs.mkdirSync(archiveDir)
  const select=mode=>{active=mode}
  await recoverVueEdit(browser,mainOrigin,archiveDir,api.requests,select,false,{
    beforeImport:beforeVueImport(mainOrigin,archiveDir,identity,api.requests,select),
  })
  api=fixtureApi(true)
  await recoverVueSnapshot(browser,mainOrigin,output,api.requests,mode=>{active=mode})
  api=fixtureApi(false,{configure:({types,items})=>{
    types.forEach(type=>type.sourceId=1)
    items[0].contentSources[0].kind='core'
  }})
  await recoverGuestChoices(browser,mainOrigin,output,api.requests,mode=>{active=mode})
  api=fixtureApi(true)
  await recoverMasterWorkspace(browser,mainOrigin,output,api.requests,mode=>{active=mode})
  assert.deepEqual(errors,[])
  assert.deepEqual(source,fs.readFileSync(path.join(vue,'index.html')))
  console.log('Vue on the main origin, Compose on the preview origin, Vue-only rollback OK',output)
} finally {
  try { await browser?.close() }
  finally {
    legacyServer.closeAllConnections()
    legacyServer.close()
    server.closeAllConnections()
    server.close()
    await host.close()
  }
}
