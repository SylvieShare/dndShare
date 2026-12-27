import assert from 'node:assert/strict'

// Use the disposable local character and its real document patch handler.
export async function weaponSmoke(page, url, capture, requests) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  const endpoint = url + 'api/char/hero'
  const original = await (await page.request.get(endpoint)).json()
  const blade = {uid: 'blade', item_id: 232, proficient: true, params: {magic_bonus: 1},
    add_attacks: [{count: 2, dice_id: 'd6', type_suggest_id: 5}]}
  const seeded = await page.request.patch(endpoint + '/data', {data: {
    baseVersion: original.version, mutationId: '4e12270a-ff59-4c75-afa8-d89b29e48ea9',
    patches: [{op: 'set', path: ['values','weapon'], value: [blade]}],
  }})
  assert.ok(seeded.ok())
  await page.route('**/api/items/by-ids**', async route => {
    const json = await (await route.fetch()).json()
    const item = json.items.find(row => row.id === 232)
    if (item) item.data.universe_attacks = [{count: 1, dice_id: 'd10'}]
    await route.fulfill({json})
  })
  const tap = async (x,y) => { await page.mouse.click(x,y); await page.waitForTimeout(580) }
  const start = requests.length
  await page.setViewportSize({width:390,height:915})
  await page.goto(url + '#/char/hero?tab=weapons')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2000)
  assert.ok(requests.slice(start).includes('GET /char/hero'),page.url())
  await capture('weapon-card')
  await tap(135,254)
  await capture('weapon-menu')
  await tap(117,365)
  await capture('weapon-editor')
  await tap(207,524)
  await capture('weapon-edited-die')
  const edit = page.waitForResponse(r => r.url() === endpoint + '/data' && r.request().method() === 'PATCH', {timeout:8000})
  await tap(320,881)
  assert.ok((await edit).ok())
  const saved = await (await page.request.get(endpoint)).json()
  const weapon = saved.data.values.weapon[0]
  assert.equal(weapon.uid, blade.uid)
  assert.deepEqual(weapon.add_attacks, [{count:2,dice_id:'d8',type_suggest_id:5}])
  await page.waitForTimeout(750)
  await tap(191,331)
  await capture('weapon-attack')
  const roll = page.waitForResponse(r => r.url() === endpoint + '/dice-roll' && r.request().method() === 'POST', {timeout:8000})
  await tap(325,882)
  const response = await roll
  assert.ok(response.ok())
  const plan = response.request().postDataJSON().prepared
  assert.equal(plan.request.targetUid, blade.uid)
  assert.equal(plan.flat, 2)
  await capture('weapon-notice')
  await tap(354,810)
  await tap(202,420)
  await capture('weapon-damage')
  await tap(325,882)
  await capture('weapon-damage-notice')
  assert.deepEqual(requests.slice(start).filter(row => !row.startsWith('GET ')),
    ['PATCH /char/hero/data','POST /char/hero/dice-roll'])
}
