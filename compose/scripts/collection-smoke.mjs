import assert from 'node:assert/strict'

// Duplicate our synthetic D&D sheet, change just the copy, then remove that copy.
export async function collectionSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/chars')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(460)
  }
  async function change(method,path,x,y) {
    const expected=page.waitForResponse(r=>r.request().method()===method && r.url()===url+'api/'+path,{timeout:8500})
    await tap(x,y)
    const result=await expected
    assert.ok(result.ok())
    return result.request()
  }
  await tap(346,315)
  await capture('characters-menu')
  await change('POST','char/hero/clone',311,370)
  await tap(148,480)
  await page.waitForTimeout(900)
  assert.equal(new URL(page.url()).hash,'#/char/copy-hero')
  await tap(352,37)
  await tap(100,518)
  await tap(285,475)
  await capture('edition-confirm')
  assert.ok(!requests.includes('PUT /char/copy-hero/edition'))
  const update=await change('PUT','char/copy-hero/edition',285,539)
  assert.deepEqual(update.postDataJSON(),{version:4,sourceVersionId:2,confirmed:true})
  await tap(30,40)
  await capture('characters-editions')
  await tap(354,454)
  await tap(314,558)
  await capture('characters-delete')
  assert.ok(!requests.includes('DELETE /char/copy-hero'))
  await change('DELETE','char/copy-hero',285,507)
  assert.ok(!requests.includes('DELETE /char/hero'))
  await page.goto(url+'#/maps')
  await page.waitForTimeout(900)
  await tap(117,501)
  await capture('maps-publish-confirm')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(400)
  assert.ok(!requests.some(r=>r.endsWith('/publish')))
}
