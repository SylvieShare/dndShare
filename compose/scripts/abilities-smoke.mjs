import assert from 'node:assert/strict'

// Dedicated local sheet so the creation, level-up and printing scenarios stay independent.
export async function abilitiesSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url+'#/char/apprentice')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:55})
    await page.waitForTimeout(440)
  }
  async function commit(x,y) {
    const done=page.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===url+'api/char/apprentice/data',{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    await page.waitForTimeout(550)
    return result.request().postDataJSON().patches
  }
  const start=requests.length
  await tap(710,114)
  await tap(644,446)
  await capture('ability-options',1200)
  await tap(937,566)
  await capture('ability-selected')
  const selected=await commit(915,562)
  const abilities=selected.find(change=>change.path.join('.')==='values.abilities_class').value
  assert.deepEqual(abilities.map(a=>a.id),[131,132])
  assert.equal(abilities[1].selection_source,131)
  assert.ok(abilities[1].uid)
  const spells=selected.find(change=>change.path.join('.')==='values.spells').value
  assert.equal(spells.grants[0].id,96)
  assert.equal(spells.grants[0].source.item_id,132)
  assert.equal(spells.tabs[0].key,'bard')
  await tap(835,111)
  await tap(588,314)
  await tap(558,415)
  await capture('expiry-confirm')
  const writes=()=>requests.slice(start).filter(r=>r.startsWith('PATCH '))
  assert.equal(writes().length,1)
  await tap(508,468)
  assert.equal(writes().length,1)
  await tap(558,415)
  const expiry=await commit(547,407)
  assert.equal(expiry[0].op,'remove')
  assert.equal(expiry[0].path.at(-1).id,'chalk')
  assert.deepEqual(expiry.find(change=>change.path.at(-1)==='slots').value,{rope:1})
  assert.equal(writes().length,2)
  await capture('expiry-removed')
}
