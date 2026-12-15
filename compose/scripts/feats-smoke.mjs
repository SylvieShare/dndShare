import assert from 'node:assert/strict'

// Toggle an eligible feat through a stat edit. The handbook grants the same
// spell as the character's original book, which must survive removal.
export async function featsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/pupil/data'
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/pupil')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:65})
    await page.waitForTimeout(495)
  }
  async function commit(x,y) {
    const written=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint,{timeout:8500})
    await tap(x,y)
    const result=await written
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    assert.ok(body.mutationId)
    await page.waitForTimeout(580)
    return Object.fromEntries(body.patches.map(row=>[row.path.join('.'),row.value]))
  }
  const writes=()=>requests.filter(s=>s==='PATCH /char/pupil/data').length
  const start=writes()
  await tap(221,181)
  async function scroll(distance){
    await page.mouse.move(170,758)
    await page.mouse.wheel(0,distance)
    await page.waitForTimeout(770)
  }
  await scroll(2000)
  await tap(337,839)
  await tap(123,471)
  await capture('feat-requirements')
  assert.equal(writes(),start)
  const pending=await commit(261,565)
  assert.deepEqual(Object.keys(pending),['values.abilities_feats'])
  const initial=pending['values.abilities_feats'][0]
  assert.equal(initial.id,178)
  assert.equal(initial.count,3)
  assert.equal(initial.requirements_met,false)
  await tap(29,176)
  await tap(72,264)
  const enabled=await commit(303,290)
  assert.equal(enabled['values.STR.value.base'],10)
  assert.equal(enabled['values.DEX'].value.bonuses[0].sourceFeatKey,'feat:178')
  assert.equal(enabled['values.abilities_feats'][0].requirements_met,undefined)
  assert.equal(enabled['values.spells'].grants[0].source.item_id,178)
  assert.equal(enabled['values.spells'].tabs[0].spells[1].key,'spark')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(450)
  await tap(223,182)
  await scroll(-2000)
  await capture('feat-active')
  const spent=await commit(118,559)
  assert.equal(Object.values(spent)[0].count,2)
  await scroll(2000)
  await tap(336,801)
  await tap(291,430)
  await capture('feat-remove')
  assert.equal(writes(),start+3)
  const removed=await commit(278,540)
  assert.deepEqual(removed['values.abilities_feats'],[])
  assert.deepEqual(removed['values.DEX'].value.bonuses,[])
  assert.deepEqual(removed['values.spells'].grants,[])
  assert.deepEqual(removed['values.spells'].tabs,enabled['values.spells'].tabs)
  assert.equal(writes(),start+4)
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1400)
  const saved=await (await page.request.get(url+'api/char/pupil')).json()
  assert.equal(saved.data.values.STR.value.base,10)
  assert.equal(saved.data.values.DEX.value.base,16)
  assert.deepEqual(saved.data.values.spells.tabs,enabled['values.spells'].tabs)
}
