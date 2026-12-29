import assert from 'node:assert/strict'

// Fixed coordinates target the synthetic D&D character on the local phone layout.
export async function metricsSmoke(page, url, capture, requests) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  await page.setViewportSize({width: 390, height: 915})
  // A hash change on the booting home page can race its initial redirect.
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===url+'api/char/hero/sessions' && r.ok())
  await page.goto(url + '#/char/hero')
  await ready
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2000)
  async function tap(x, y) {
    await page.mouse.click(x, y)
    await page.waitForTimeout(550)
  }
  const writes = () => requests.filter(row => row === 'PATCH /char/hero/data').length
  const endpoint = url + 'api/char/hero/data'
  async function save(field) {
    const sent = page.waitForResponse(r => r.url() === endpoint && r.request().method() === 'PATCH', {timeout: 8500})
    await tap(310, 884)
    const response = await sent
    assert.ok(response.ok())
    const [patch] = response.request().postDataJSON().patches
    assert.deepEqual(patch.path, ['values', field])
    await page.waitForTimeout(750)
    return patch.value
  }
  const initial = writes()
  await tap(99, 109)
  await tap(344, 739)
  await tap(210, 884)
  assert.equal(writes(), initial, 'Cancelling a speed edit wrote to the sheet')

  await tap(32, 109)
  await tap(311, 805)
  await tap(85, 802)
  await page.keyboard.type('Ward')
  await tap(290, 802)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('2')
  await capture('metrics-armor')
  assert.deepEqual((await save('armor')).bonuses, [{name: 'Ward', value: 2}])

  await tap(99, 109)
  await tap(344, 739)
  assert.equal((await save('speed')).base, 1)
  await tap(159, 109)
  await tap(338, 665)
  assert.equal((await save('initiative')).use_dex, true)
  await tap(225, 109)
  await tap(335, 680)
  assert.equal((await save('prof_bonus')).auto, false)

  await tap(291, 109)
  await tap(214, 261)
  await capture('metrics-dice')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(356, 109)
  await tap(170, 747)
  const states = await save('states')
  assert.equal(states[0].effect_id, 190)
  await tap(356, 109)
  await capture('metrics-active')
  assert.equal(writes(), initial + 5)
}
