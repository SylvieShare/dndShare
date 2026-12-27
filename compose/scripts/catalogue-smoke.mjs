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
    const finished=page.waitForResponse(r=>r.request().method()==='POST' && r.url()===url+'api/'+path,{timeout:8500})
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
  await tap(128,443)
  await page.keyboard.type('Dialects',{delay:40})
  if (process.argv.includes('--restore-form')) {
    await page.waitForTimeout(420)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1900)
    await tap(346,90)
    await capture('dictionary-restored')
    assert.equal(requests.filter(r=>r==='POST /suggest/1').length,0)
  }
  const sent=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===url+'api/suggest/1',{timeout:8500})
  await tap(320,882)
  const result=await sent
  assert.ok(result.ok())
  const word=result.request().postDataJSON()
  assert.equal(word.value,'Dialects')
  await capture('catalogue-word')
}
