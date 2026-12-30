import assert from 'node:assert/strict'

// Dedicated tablet character. Re-open over the same store after spending charges
// and after the dice-based restorations. The personal item counter stays separate.
export async function resourcesSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:834,height:1100})
  const hero=url+'api/char/rested'
  const read=async()=> (await (await page.request.get(hero)).json()).data.values
  const start=requests.length
  async function tap(x,y){
    await page.mouse.click(x,y,{delay:55})
    await page.waitForTimeout(510)
  }
  async function reopen(){
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(3000)
  }
  async function patch(x,y){
    const done=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===hero+'/data',{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    assert.ok(body.mutationId)
    await page.waitForTimeout(510)
    return Object.fromEntries(body.patches.map(r=>[r.path.join('.'),r.value]))
  }
  async function close(){
    await page.keyboard.press('Escape')
    await page.waitForTimeout(420)
  }
  await page.goto(url+'#/char/rested')
  await reopen()
  await tap(740,41)
  await tap(477,112)
  await tap(301,446)
  await tap(645,593)
  await capture('rest-short')
  assert.ok(requests.slice(start).every(s=>s.startsWith('GET ')))
  const short=await patch(622,756)
  assert.equal(short['values.hp'].hitDice[0].used,2)
  assert.equal(short['values.hp'].temp,2)
  assert.ok(short['values.hp'].current>=7 && short['values.hp'].current<=14)
  assert.equal(short['values.resources'][0].value,4)
  assert.equal(short['values.spells'].slot_pools.long_rest[0].used,1)
  await capture('rest-short-result')
  await close()
  await tap(529,220)
  await capture('rest-dawn')
  const sunrise=await patch(612,622)
  assert.deepEqual(Object.keys(sunrise),['values.abilities_story'])
  const light=sunrise['values.abilities_story'][0]
  assert.equal(light.id,179)
  assert.ok(light.count>=1 && light.count<=4)
  await capture('rest-dawn-result')
  await reopen()
  const fresh=await read()
  assert.equal(fresh.hp.current,short['values.hp'].current)
  assert.equal(fresh.abilities_story[0].count,light.count)
  await tap(323,178)
  await capture('resource-list')
  // Charge pips are one-based. Pressing the second filled pip leaves only the first.
  const spent=await patch(82,306)
  assert.equal(spent['values.resources'][0].value,1)
  await tap(794,245)
  await capture('resource-config')
  await tap(638,654)
  const hidden=await patch(626,730)
  assert.deepEqual(hidden['values.resource_visibility'],{'abilities:abilities_story:179':false})
  await reopen()
  const saved=await read()
  assert.equal(saved.resources[0].value,1)
  assert.equal(saved.resource_visibility['abilities:abilities_story:179'],false)
  assert.equal(saved.abilities_story[0].count,light.count)
  await tap(323,178)
  await capture('resource-hidden')
}

export async function mixedRowsSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/hero'
  const read=async()=> (await (await page.request.get(endpoint)).json()).data.values
  const original=await read()
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===endpoint+'/sessions'&&r.ok())
  await page.goto(url+'#/char/hero?tab=abilities')
  await ready
  await capture('mixed-list',2100)
  await tap(344,245)
  await capture('mixed-resources')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  assert.deepEqual(await read(),original)
  const saved=page.waitForResponse(r=>r.url()===endpoint+'/data'&&r.request().method()==='PATCH',{timeout:8000})
  await tap(82,307)
  assert.ok((await saved).ok())
  const expected=structuredClone(original)
  expected.resources[1].value=1
  assert.deepEqual(await read(),expected)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('mixed-reopen',2000)
  assert.deepEqual(await read(),expected)
  assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,1)
  await tap(344,439)
  await capture('mixed-defenses')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  await tap(344,556)
  await capture('mixed-training')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  assert.deepEqual(await read(),expected)
  assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,1)
}
