import assert from 'node:assert/strict'

// Standalone fixture with a single free repeat, on-device and in a session.
export async function rerollSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/lucky')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(550)
  }
  async function roll(x,y) {
    const response=page.waitForResponse(r=>r.request().method()==='POST' &&
      r.url()===url+'api/char/lucky/dice-roll',{timeout:8500})
    await tap(x,y)
    const result=await response
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  const start=requests.length
  await tap(111,178)
  await tap(99,484)
  await tap(116,423)
  const first=await roll(262,616)
  await capture('reroll-available')
  const next=await roll(138,564)
  assert.equal(first.sessionUuid,next.sessionUuid)
  assert.equal(next.prepared.mode,'advantage')
  assert.equal(next.prepared.flat,first.prepared.flat)
  assert.deepEqual(next.prepared.request,first.prepared.request)
  assert.deepEqual(next.patches,[])
  assert.notEqual(next.clientActionId,first.clientActionId)
  await capture('reroll-used')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(550)
  await tap(99,484)
  await tap(157,551)
  await capture('local-reroll')
  await tap(131,514)
  await capture('local-reroll-used')
  assert.deepEqual(requests.slice(start).filter(row=>!row.startsWith('GET ')),
    ['POST /char/lucky/dice-roll','POST /char/lucky/dice-roll'])
  await page.reload()
  await page.waitForSelector('canvas')
}
