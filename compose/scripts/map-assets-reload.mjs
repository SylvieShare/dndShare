import assert from 'node:assert/strict'
import {once} from 'node:events'
import http from 'node:http'
import {fileURLToPath} from 'node:url'
import {mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {fixtureServer} from './fixture-server.mjs'
import {mapAssetFixture} from './map-asset-fixture.mjs'
import {databaseBrowser} from './postgres-session.mjs'
import {bluePixels,waitForBlue} from './map-frame-check.mjs'
import {browserHost} from '../../scripts/release/browser-host.mjs'

const output=process.argv.find(arg=>arg.startsWith('--output='))?.slice(9)
assert.ok(output)
mkdirSync(output,{recursive:true})
const site=process.argv.find(arg=>arg.startsWith('--site='))?.slice(7)
const fixture=mapAssetFixture()
let browser,host
const server=site?http.createServer((req,res)=>{
  if(req.url.startsWith('/api/'))return fixture.api.handle(req,res)
  host.serve(req,res,'standalone','dndshare.ru')
}):fixtureServer(fixture.api)
try{
  if(site)host=await browserHost(fileURLToPath(new URL('../..',import.meta.url)),site,300,{standalone:true})
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  const launch=await databaseBrowser(origin,'map-assets-reload')
  browser=launch.browser
  const workers=site?'allow':'block'
  const editor=await (await launch.newContext(workers)).newPage()
  const display=await (await launch.newContext(workers)).newPage()
  const route=path=>origin+(site?'':'/#')+path
  const tap=async(page,x,y)=>{await page.mouse.click(x,y,{delay:70});await page.waitForTimeout(650)}
  const shot=(page,name)=>page.screenshot({path:join(output,name+'.png')})
  const ready=(page,path,timeout=20000)=>page.waitForResponse(r=>r.url()===origin+path&&r.ok(),{timeout})
  const privateMap='/api/maps/library'
  async function draftTitle() {
    return editor.evaluate(()=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-compose')
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const row=db.transaction('records','readonly').objectStore('records').get('account:7:map:library')
        row.onerror=()=>{db.close();reject(row.error)}
        row.onsuccess=()=>{db.close();resolve(JSON.parse(row.result??'null')?.title)}
      }
    }))
  }
  const firstModel=ready(editor,fixture.privatePath)
  await editor.goto(route('/maps/editor/library'),{waitUntil:'domcontentloaded'})
  await firstModel
  await editor.waitForSelector('canvas')
  await editor.waitForTimeout(2500)
  await shot(editor,'editor-initial')
  const firstScreen=ready(display,fixture.publicPath)
  await display.goto(route('/map-screen/DEMO'),{waitUntil:'domcontentloaded'})
  await firstScreen
  await display.waitForSelector('canvas')
  await display.waitForTimeout(2300)
  await shot(display,'display-initial')
  const crop={x:57,y:390,width:125,height:135}
  const originalDisplay=await display.screenshot({clip:crop})
  assert.ok(await bluePixels(editor)<175)
  assert.ok(await bluePixels(display)<175)

  await tap(editor,172,33)
  await tap(editor,145,450)
  await editor.keyboard.press('Control+A')
  await editor.keyboard.press('Backspace')
  await editor.waitForTimeout(140)
  await editor.keyboard.insertText('Карта с черновиком')
  await tap(editor,293,517)
  assert.equal(await draftTitle(),'Карта с черновиком')
  await tap(editor,356,33)
  await shot(editor,'model-picker')
  await tap(editor,121,491)
  await shot(editor,'brush-selected')
  await tap(editor,356,33)

  const unchanged=()=>fixture.assetHits.filter(url=>url.startsWith(fixture.privatePath+'/'+fixture.stable+'/')).length
  const baseline=unchanged()
  assert.equal(baseline,1)
  fixture.fail(true)
  const failed=editor.waitForResponse(r=>r.url()===origin+fixture.privatePath&&r.status()===503,{timeout:10000})
  await tap(editor,160,606)
  await failed
  await shot(editor,'catalogue-error')
  assert.equal(await draftTitle(),'Карта с черновиком')
  assert.equal(unchanged(),baseline)
  assert.ok(await bluePixels(editor)<175)

  await display.context().setOffline(true)
  await display.waitForTimeout(5800)
  fixture.fail(false)
  fixture.publish()
  const catalogue=ready(editor,fixture.privatePath)
  const editorTexture=ready(editor,fixture.newer)
  await tap(editor,160,627)
  assert.equal((await (await catalogue).json())[0].name,'Куб с мозаикой')
  await editorTexture
  await shot(editor,'updated-picker')
  await tap(editor,289,606)
  await waitForBlue(editor)
  await shot(editor,'updated-editor')
  assert.equal(unchanged(),baseline)
  assert.equal(await draftTitle(),'Карта с черновиком')
  assert.ok(!fixture.api.requests.includes('PATCH /maps/library'))
  assert.ok(!fixture.assetHits.includes(fixture.publicNewer))

  const publicTexture=ready(display,fixture.publicNewer)
  await display.context().setOffline(false)
  await publicTexture
  await waitForBlue(display)
  await shot(display,'updated-display')
  assert.equal((await (await editor.request.get(origin+privateMap)).json()).document.objects[0].modelId,fixture.changing)
  assert.equal(fixture.assetHits.filter(url=>url===fixture.newer).length,1)
  assert.equal(fixture.assetHits.filter(url=>url===fixture.publicNewer).length,1)
  if(process.argv.includes('--poll')){
    const nextVersion=ready(display,fixture.publicOriginal,80000)
    fixture.restore()
    await nextVersion
    let restored=false
    for(let i=0;i<60&&!restored;i++){
      await display.waitForTimeout(140)
      restored=(await display.screenshot({clip:crop})).equals(originalDisplay)
    }
    assert.ok(restored,'The live display did not render the revision loaded by the catalogue poll')
    await shot(display,'display-poll')
  }
  console.log('Verified new texture in the editor and display, preserved draft and unchanged geometry')
}finally{
  await browser?.close()
  server.closeAllConnections()
  server.close()
  await host?.close()
}
