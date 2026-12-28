import {createdResource} from './creation-requests.mjs'
import assert from 'node:assert/strict'

// This origin is an isolated synthetic account. Do not select a local user file.
export async function dictionarySvgSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/dictionary/1')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1900)
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(580)}
  const endpoint=url+'api/suggest/1/88'
  const uploads=[]
  await page.route(endpoint+'/svg',async route=>{
    const upload=route.request()
    const bytes=upload.postDataBuffer().toString()
    uploads.push(bytes)
    if(uploads.length===1)return route.abort('internetdisconnected')
    return route.continue()
  })
  await tap(346,90)
  await capture('svg-form')
  await tap(120,380)
  await page.keyboard.type('Moon',{delay:45})
  async function pick(x,y,text) {
    const opening=page.waitForEvent('filechooser',{timeout:6000})
    await tap(x,y)
    const chooser=await opening
    await chooser.setFiles({name:'moon.svg',mimeType:'image/svg+xml',buffer:Buffer.from(text)})
    await page.waitForTimeout(600)
  }
  await pick(319,300,'<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="8" data-label="ignored"/></svg>')
  await capture('svg-preview')
  assert.equal(uploads.length,0)
  await tap(316,881)
  await capture('svg-retry',1300)
  assert.equal(uploads.length,1)
  await tap(316,881)
  await page.waitForURL(url+'#/handbook/dictionary/1/88',{timeout:8500})
  await capture('svg-saved')
  assert.equal(uploads.length,2)
  for(const body of uploads){
    assert.match(body,/Content-Type: image\/svg\+xml/i)
    assert.match(body,/filename="icon.svg"/)
    assert.match(body,/<svg .*<path .*currentColor/)
    assert.doesNotMatch(body,/data-label|ignored/)
  }
  assert.equal(requests.filter(r=>createdResource(r)==='suggest/1').length,1)
  const read=async()=> (await (await page.request.get(url+'api/suggest/1')).json()).items.find(w=>w.id===88)
  assert.equal((await read()).svgId,42)
  await tap(330,161)
  await tap(167,221)
  await capture('svg-edit')
  await tap(336,300)
  await capture('svg-cleared')
  await tap(320,884)
  await page.waitForTimeout(700)
  assert.equal((await read()).svgId,null)
  assert.equal(uploads.length,2)
  assert.equal(requests.filter(r=>r==='PUT /suggest/1/88').length,2)
  console.log('Confirmed SVG upload, partial retry, one created word and removal')
}
