import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'

const image = fileURLToPath(new URL('../../frontend/public/brand-mark.webp', import.meta.url))

// Use the signed-in, local-only test user. No mutations are made to catalogue content outside this fixture.
export async function catalogueSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/8')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(420)
  }
  async function mutate(method,path,x,y) {
    const done=page.waitForResponse(r=>r.request().method()===method && r.url()===url+'api/'+path,{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  await tap(346,94)
  await tap(121,441)
  await page.keyboard.type('Test hero',{delay:30})
  await tap(105,524)
  await page.keyboard.type('Record',{delay:40})
  await capture('catalogue-new')
  const item=await mutate('POST','items',278,615)
  assert.equal(item.typeId,8)
  assert.equal(item.data.desc,'Record')
  assert.equal(item.compatibility[0].sourceVersionId,1)
  await page.waitForURL(url+'#/handbook/item/117',{timeout:5500})
  await page.waitForTimeout(950)
  await tap(335,112)
  await capture('catalogue-edit')
  await tap(155,421)
  await page.keyboard.type('Hero',{delay:40})
  const update=await mutate('PUT','items/117',265,702)
  assert.equal(update.nameEn,'Hero')
  assert.equal(update.data.desc,'Record')
  assert.ok(!('contentSourceIds' in update))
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
  await tap(330,110)
  await tap(280,248)
  await pick(169,552)
  await capture('catalogue-art')
  assert.ok(!requests.some(r=>r.endsWith('cover-image')))
  const art=await confirm('items/117/cover-image',277,590)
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
  await pick(176,436)
  await capture('character-crop')
  const icon=await confirm('char/hero/icon-image',275,675)
  await capture('character-icon')
  assert.ok(icon.iconImageId>0)
  assert.ok(requests.slice(requests.lastIndexOf('POST /char/hero/icon-image')+1).includes('GET /char/hero'))
  await page.goto(url+'#/handbook/dictionary/1')
  await page.waitForTimeout(1100)
  await tap(346,90)
  await tap(128,326)
  await page.keyboard.type('Dialects',{delay:40})
  const word=await mutate('POST','suggest/1',274,638)
  assert.equal(word.value,'Dialects')
  await capture('catalogue-word')
  assert.ok(!requests.some(r=>r.endsWith('make-base')))
}
