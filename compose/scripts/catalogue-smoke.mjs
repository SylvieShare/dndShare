import assert from 'node:assert/strict'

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
