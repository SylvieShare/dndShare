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
  await tap(150,176)
  await capture('spell-book')
  // Fill and restore via the actual orbs, then verify the cast separately.
  async function setSlots(x,used) {
    const saved=page.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===url+'api/char/hero/data')
    await tap(x,375)
    assert.ok((await saved).ok())
    const sheet=await (await page.request.get(url+'api/char/hero')).json()
    assert.equal(sheet.data.values.spells.slot_pools.long_rest[0].used,used)
  }
  await setSlots(133,3)
  await setSlots(178,1)
  const first=requests.length
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,530)
  await page.waitForTimeout(600)
  await tap(114,615)
  await capture('spell-options')
  await tap(120,294)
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
  await page.mouse.move(150,520)
  await page.mouse.wheel(0,-1200)
  await page.waitForTimeout(600)
  await capture('spell-concentration')
  await tap(292,343)
  const ended=await perform('concentration',270,504)
  assert.equal(ended.endId,'90cb50e9-38d4-40ab-812a-1e4ffb2b364d')
  assert.equal(ended.version,cast.version+1)
  const slots=await page.evaluate(async()=> (await (await fetch('/api/char/hero')).json()).data.values.spells.slot_pools)
  assert.equal(slots.long_rest[0].used,2)
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),
    ['POST /char/hero/spell-cast','POST /char/hero/concentration'])
  // The attack metric opens the full roll editor in one tap.
  await page.goto(url+'#/char/hero?tab=spells')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,530)
  await page.waitForTimeout(600)
  await tap(120,710)
  await tap(175,807)
  await capture('spell-attack-editor')
  const attack = await perform('dice-roll',330,883)
  assert.equal(attack.prepared.request.spellKey,'spark')
  assert.equal(attack.prepared.mode,'advantage')
  assert.equal(attack.prepared.flat,6)
  await capture('spell-attack-result')
}
