import fs from 'node:fs'
import assert from 'node:assert/strict'
import {testPattern,checkVideo,checkVideoBack} from './display-smoke.mjs'

// A GM can stage files, preview and cancel a broadcast without exposing a draft.
// The same pattern is decoded in two independent players, both on loopback.
export async function materialsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/sessions/table/'
  const clip='https://storage.yandexcloud.net/dndshare/fixtures/clip.webm'
  const buffer=await testPattern(page)
  const image=fs.readFileSync(new URL('../decals/rune.png',import.meta.url))
  const original=await (await page.request.get(endpoint+'presentation')).json()
  const serve=route=>route.fulfill({contentType:'video/webm',body:buffer,headers:{'cache-control':'no-store'}})
  const servePng=route=>route.fulfill({contentType:'image/png',body:image,headers:{'access-control-allow-origin':'*'}})
  const images='https://dndshare.ru/api/storage/images/**'
  const start=requests.length
  const changes=()=>requests.slice(start).filter(r=>/^(PUT|PATCH|POST|DELETE) \/(sessions\/table\/(materials|presentation)|storage\/)/.test(r))
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:75});await page.waitForTimeout(540)}
  const choose=async(x,y,movie)=>{
    const next=page.waitForEvent('filechooser',{timeout:5500})
    await tap(x,y)
    const chooser=await next
    assert.equal(await chooser.element().getAttribute('accept'),movie?'video/*':'image/*')
    const response=page.waitForResponse(r=>r.request().method()==='POST' &&
      r.url()===url+'api/storage/'+(movie?'videos':'images'),{timeout:8000})
    await chooser.setFiles(movie ? {name:'Test.webm',mimeType:'video/webm',buffer}
      : {name:'Symbol.png',mimeType:'image/png',buffer:image})
    assert.ok((await response).ok())
    await page.waitForTimeout(820)
  }
  await page.route(clip,serve)
  await page.route(images,servePng)
  try {
    await page.setViewportSize({width:390,height:915})
    await page.goto(url+'#/sessions/table?view=materials&material=22')
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1750)
    await capture("materials-entry",150)
    await tap(342,218)
    await capture("materials-add",150)
    await tap(108,553)
    await page.keyboard.type('Test',{delay:40})
    await tap(293,618)
    await capture("materials-kinds",160)
    await tap(90,365)
    await capture("materials-image-input",150)
    if(process.argv.includes('--upload-retry')){
      const pick=async (files,y=618)=>{
        const pending=page.waitForEvent('filechooser',{timeout:5500})
        await tap(122,y)
        const chooser=await pending
        assert.equal(await chooser.element().getAttribute('accept'),'image/*')
        await chooser.setFiles(files)
        await page.waitForTimeout(650)
      }
      await pick([])
      assert.deepEqual(changes(),[])
      await capture('materials-upload-cancel',120)
      await pick({name:'Other.txt',mimeType:'text/plain',buffer:Buffer.from('other')})
      assert.deepEqual(changes(),[])
      await capture('materials-upload-invalid',120)
      await pick({name:'TooLarge.png',mimeType:'image/png',buffer:Buffer.alloc(15*1024*1024+1)},586)
      assert.deepEqual(changes(),[])
      await capture('materials-upload-limit',120)
    }
    await choose(122,process.argv.includes('--upload-retry')?586:618,false)
    await capture('materials-picture',150)
    await tap(290,342)
    await capture("materials-video-kinds",160)
    await tap(90,489)
    await capture("materials-video-input",160)
    await choose(122,618,true)
    await capture('materials-video',150)
    const uploads=['POST /storage/images','POST /storage/videos']
    assert.deepEqual(changes(),uploads)
    const post=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===endpoint+'materials',{timeout:8500})
    await tap(316,881)
    const created=await post
    assert.ok(created.ok())
    const body=created.request().postDataJSON()
    assert.deepEqual([body.name,body.kind,body.assetId,body.noteStyle,body.content],['Test','video',1071,null,null])
    assert.ok(!('assetUrl' in body))
    const {id}=await created.json()
    await capture('materials-card')
    assert.ok(page.url().endsWith('?view=materials&material='+id))
    assert.equal(await page.locator('video').count(),0,'Selecting a card started playback')
    await tap(183,736)
    await checkVideo(page)
    await capture('materials-preview',150)
    const box=await page.locator('video').boundingBox()
    assert.ok(box.width>230&&box.x>=20&&box.y>130&&box.y+box.height<760,JSON.stringify(box))
    await tap(281,582)
    await page.waitForFunction(()=>!document.querySelector('video'),null,{timeout:2500})
    await tap(150,659)
    await capture('materials-confirm',150)
    await tap(187,533)
    assert.deepEqual(changes(),[...uploads,'POST /sessions/table/materials'])
    await tap(150,659)
    const sent=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url()===endpoint+'presentation',{timeout:8500})
    await tap(280,534)
    const display=(await sent).request().postDataJSON()
    assert.deepEqual([display.mode,display.visible,display.materialId],['material',true,id])
    assert.equal(display.expectedRevision,original.revision)
    assert.equal(display.expectedMaterialVersion,'fixture-v1')
    for(const key of ['effect','transition','displayScale','broadcastMusic','showHealth','healthDisplay','showGraveyard'])
      assert.equal(display[key],original[key],key)
    assert.deepEqual(changes(),[...uploads,'POST /sessions/table/materials','PUT /sessions/table/presentation'])
    await page.goto(url+'#/screen/DEMO')
    await checkVideo(page)
    await capture('materials-player',150)
    await page.waitForTimeout(750)
    await checkVideoBack(page)
    await tap(366,24)
    await page.waitForFunction(()=>!document.querySelector('video'),null,{timeout:3000})
    assert.ok(!page.url().endsWith('#/screen/DEMO'))
  } finally {
    await page.request.put(endpoint+'presentation',{data:original})
    await page.unroute(clip,serve)
    await page.unroute(images,servePng)
  }
}
