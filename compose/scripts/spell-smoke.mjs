import assert from 'node:assert/strict'

// This local scenario spends exactly one slot and ends only the resulting concentration.
export async function spellSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/hero')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(480)
  }
  async function perform(action,x,y) {
    const wait = page.waitForResponse(r=>r.request().method()==='POST' &&
      r.url()===url+'api/char/hero/'+action,{timeout:8500})
    await tap(x,y)
    const result = await wait
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  const first=requests.length
  await tap(150,176)
  await capture('spell-book')
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,530)
  await page.waitForTimeout(600)
  await tap(114,710)
  await capture('spell-options')
  await tap(120,452)
  await tap(285,443)
  await capture('spell-targets')
  assert.ok(requests.slice(first).every(r=>r.startsWith('GET ')))
  const cast=await perform('spell-cast',271,596)
  assert.equal(cast.spendSlot,true)
  assert.equal(cast.pool,'long_rest')
  assert.equal(cast.castLevel,1)
  assert.equal(cast.spellId,96)
  assert.deepEqual(cast.targets,['self'])
  assert.ok(cast.clientActionId)
  await page.waitForTimeout(600)
  await tap(271,506)
  await page.mouse.move(150,520)
  await page.mouse.wheel(0,-1200)
  await page.waitForTimeout(600)
  await capture('spell-concentration')
  await tap(79,317)
  const ended=await perform('concentration',270,504)
  assert.equal(ended.endId,'90cb50e9-38d4-40ab-812a-1e4ffb2b364d')
  assert.equal(ended.version,cast.version+1)
  const slots=await page.evaluate(async()=> (await (await fetch('/api/char/hero')).json()).data.values.spells.slot_pools)
  assert.equal(slots.long_rest[0].used,2)
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),
    ['POST /char/hero/spell-cast','POST /char/hero/concentration'])
  await page.reload()
  await page.waitForSelector('canvas')
}
