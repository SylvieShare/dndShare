import assert from 'node:assert/strict'
import {once} from 'node:events'
import {mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {fixtureServer} from './fixture-server.mjs'
import {mapAssetFixture} from './map-asset-fixture.mjs'
import {databaseBrowser} from './postgres-session.mjs'

const output=process.argv.find(arg=>arg.startsWith('--output='))?.slice(9)
assert.ok(output)
mkdirSync(output,{recursive:true})
const fixture=mapAssetFixture()
const server=fixtureServer(fixture.api)
let browser
try{
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  const launch=await databaseBrowser(origin,'map-assets-reload')
  browser=launch.browser
  const editor=await (await launch.newContext()).newPage()
  const display=await (await launch.newContext()).newPage()
  const tap=async(page,x,y)=>{await page.mouse.click(x,y,{delay:70});await page.waitForTimeout(650)}
  const shot=(page,name)=>page.screenshot({path:join(output,name+'.png')})
  const ready=(page,path,timeout=20000)=>page.waitForResponse(r=>r.url()===origin+path&&r.ok(),{timeout})
  const privateMap='/api/maps/library'
  async function bluePixels(page){
    const png=(await page.screenshot()).toString('base64')
    return page.evaluate(async png=>{
      const image=new Image()
      image.src='data:image/png;base64,'+png
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const width=image.width-65
      const pixels=ctx.getImageData(25,325,width,315).data
      let blue=0
      for(let i=0;i<pixels.length;i+=4){
        const [r,g,b]=[pixels[i],pixels[i+1],pixels[i+2]]
        if(b>105&&g>70&&b>r*1.4&&b>g*1.07)blue++
      }
      return blue
    },png)
  }
  async function waitForBlue(page){
    for(let i=0;i<60;i++){
      if(await bluePixels(page)>175)return
      await page.waitForTimeout(140)
    }
    throw Error('Published texture was not visible')
  }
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
  await editor.goto(origin+'/#/maps/editor/library',{waitUntil:'domcontentloaded'})
  await firstModel
  await editor.waitForSelector('canvas')
  await editor.waitForTimeout(2500)
  await shot(editor,'editor-initial')
  const firstScreen=ready(display,fixture.publicPath)
  await display.goto(origin+'/#/map-screen/DEMO',{waitUntil:'domcontentloaded'})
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
}
