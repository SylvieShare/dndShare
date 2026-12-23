import assert from 'node:assert/strict'

// Toggle an eligible feat through a stat edit. The handbook grants the same
// spell as the character's original book, which must survive removal.
export async function featsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/pupil/data'
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/pupil?tab=abilities')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(3000)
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
  await tap(144,245)
  await tap(80,401)
  await page.waitForTimeout(600)
  await tap(126,751)
  await capture('feat-requirements')
  assert.equal(writes(),start)
  const pending=await commit(301,880)
  assert.deepEqual(Object.keys(pending),['values.abilities_feats'])
  const initial=pending['values.abilities_feats'][0]
  assert.equal(initial.id,178)
  assert.equal(initial.count,3)
  assert.equal(initial.requirements_met,false)
  await tap(29,176)
  await tap(72,264)
  await tap(320,335)
  await tap(348,738)
  const enabled=await commit(312,884)
  assert.equal(enabled['values.STR.value'].base,10)
  assert.equal(enabled['values.DEX'].value.bonuses[0].sourceFeatKey,'feat:178')
  assert.equal(enabled['values.abilities_feats'][0].requirements_met,undefined)
  assert.equal(enabled['values.spells'].grants[0].source.item_id,178)
  assert.equal(enabled['values.spells'].tabs[0].spells[1].key,'spark')
  await tap(193,180)
  await capture('feat-active')
  await tap(140,292)
  const spent=await commit(94,408)
  assert.equal(Object.values(spent)[0].count,2)
  await tap(140,292)
  await tap(94,496)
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
