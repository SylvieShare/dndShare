import {creationResponse,createdResource} from './creation-requests.mjs'
import {catalogueRecordSmoke} from './catalogue-record-smoke.mjs'
import {formulaSmoke} from './formula-smoke.mjs'
import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'

const image = fileURLToPath(new URL('../shared/content/illustrations/brand_mark.webp', import.meta.url))

export async function catalogueSmoke(page,url,capture,requests) {
  const {tap}=await catalogueRecordSmoke(page,url,capture,requests)
  async function pick(x,y) {
    const picking = page.waitForEvent('filechooser',{timeout:6000})
    await tap(x,y)
    await (await picking).setFiles(image)
    await page.waitForTimeout(800)
  }
  async function confirm(path,x,y) {
    const finished=page.waitForResponse(r=>r.request().method()==='POST' && r.url().split('?')[0]===url+'api/'+path,{timeout:8500})
    await tap(x,y)
    const result=await finished
    assert.ok(result.ok())
    return result.json()
  }
  await page.waitForTimeout(750)
  await tap(326,890)
  await tap(213,295)
  await page.waitForTimeout(600)
  await pick(126,815)
  await capture('catalogue-art')
  assert.ok(!requests.some(r=>r.endsWith('cover-image')))
  const art=await confirm('items/117/cover-image',315,883)
  assert.ok(art.coverImageId>0)
  await capture('catalogue-saved')
  const fetches=()=>requests.filter(r=>r==='GET /storage/images/'+art.coverImageId).length
  assert.ok(fetches()>0)
  const initial=fetches()
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('catalogue-cached',1900)
  assert.equal(fetches(),initial)
  await page.goto(url+'#/char/hero')
  await page.waitForTimeout(1450)
  await tap(86,40)
  await tap(128,136)
  await page.waitForTimeout(600)
  await pick(139,768)
  await capture('character-crop')
  const icon=await confirm('char/hero/icon-image',275,675)
  await capture('character-icon')
  assert.ok(icon.iconImageId>0)
  assert.ok(requests.slice(requests.lastIndexOf('POST /char/hero/icon-image')+1).includes('GET /char/hero'))
  await dictionarySmoke(page,url,capture,requests)
  await formulaSmoke(page,url,capture,requests,118)
}

export async function dictionarySmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(500)}
  await page.goto(url+'#/handbook/dictionary/1')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('catalogue-dictionary',1900)
  await tap(346,90)
  await capture('catalogue-word-form')
  await tap(128,388)
  await page.keyboard.type('Dialects',{delay:40})
  if (process.argv.includes('--restore-form')) {
    await page.waitForTimeout(420)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1900)
    await tap(346,90)
    await capture('dictionary-restored')
    assert.equal(requests.filter(r=>createdResource(r)==='suggest/1').length,0)
  }
  const sent=page.waitForResponse(r=>creationResponse(r,url,'suggest/1'),{timeout:8500})
  await tap(320,882)
  const result=await sent
  assert.ok(result.ok())
  assert.equal(result.request().postDataJSON().value,'Dialects')
  const word=await result.json()
  assert.equal(word.value,'Dialects')
  await capture('catalogue-word')
  await page.waitForURL(url+'#/handbook/dictionary/1/'+word.id,{timeout:8500})
  if(!process.argv.includes('--dictionary'))return
  const curator=process.argv.includes('--curator')
  const endpoint=url+'api/suggest/1/'+word.id
  const writes=()=>requests.filter(r=>!r.startsWith('GET ')&&r.includes('/suggest/1'))
  const mutate=async(method,path,x,y)=>{
    const done=page.waitForResponse(r=>r.request().method()===method && r.url()===path,{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return result
  }
  await tap(330,162)
  await capture('word-actions')
  await tap(175,223)
  await capture('word-edit')
  await tap(310,881)
  const create=writes()[0]
  assert.equal(createdResource(create),'suggest/1')
  assert.deepEqual(writes(),[create])
  await tap(100,458)
  await page.keyboard.type('dialects',{delay:45})
  await tap(202,585)
  const edited=await mutate('PUT',endpoint,320,882)
  const body=edited.request().postDataJSON()
  assert.equal(body.code,'dialects')
  assert.match(body.color,/^#[0-9a-f]{6}$/i)
  assert.equal(body.svgChanged,false)
  await capture('word-edited')
  if(curator){
    await tap(329,162)
    await tap(171,272)
    await capture('word-confirm-public')
    const published=await mutate('POST',endpoint+'/make-base',266,511)
    assert.equal((await published.json()).userId,undefined)
    await capture('word-public')
  }
  await tap(328,160)
  await tap(175,275)
  await capture('word-confirm-delete')
  await tap(147,501)
  await capture('word-cancelled',400)
  assert.ok(!writes().some(r=>r.startsWith('DELETE')))
  await tap(328,160)
  await capture('word-again-menu',350)
  await tap(175,275)
  await capture('word-again',500)
  await mutate('DELETE',endpoint,260,501)
  await page.waitForURL(url+'#/handbook/dictionary/1',{timeout:8500})
  assert.deepEqual(writes(),[create,'PUT /suggest/1/'+word.id,
    ...(curator?['POST /suggest/1/'+word.id+'/make-base']:[]),'DELETE /suggest/1/'+word.id])
  await tap(132,90)
  await page.keyboard.type('sylvan',{delay:45})
  await capture('word-filter')
  await tap(91,165)
  await page.waitForURL(url+'#/handbook/dictionary/1/28',{timeout:5500})
  await capture('word-direct')
  await tap(79,89)
  await tap(101,167)
  await page.waitForURL(url+'#/handbook/dictionary/1/28',{timeout:5500})
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('word-reload',1650)
  for(const [width,height] of [[834,1100],[1440,940]]){
    await page.setViewportSize({width,height})
    await capture('word-panels-'+width,900)
  }
  await page.goto(url+'#/handbook/dictionary?type=3&item=3')
  await capture('word-cover',1600)
  assert.ok(requests.includes('GET /storage/images/9201'))
  await page.goto(url+'#/handbook/dictionary/3/9999')
  await capture('word-absent')
  assert.equal(writes().filter(r=>r.startsWith('DELETE')).length,1)
  console.log('Dictionary ownership, update, optional publication, cancellation, deletion, search and deep link passed')
}
