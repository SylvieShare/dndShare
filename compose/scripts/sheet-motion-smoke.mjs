import assert from 'node:assert/strict'

// Sample the actual strip while touch is still down. Checking just the end state
// would also pass when the old strip jumps after the animation.
export async function sheetMotionSmoke(page, url, capture, requests) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  const client = await page.context().newCDPSession(page)
  const start = requests.length
  await page.setViewportSize({width: 390, height: 915})
  await page.goto(url + '#/char/hero')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2100)
  const strip = () => page.screenshot({clip: {x: 2, y: 151, width: 184, height: 48}})
  const touch = (type, x) => client.send('Input.dispatchTouchEvent', {
    type, touchPoints: type === 'touchEnd' ? [] : [{x, y: 475}],
  })
  async function drag(from, to) {
    for (let step = 1; step <= 8; step++) {
      await touch('touchMove', from + (to - from) * step / 8)
      await page.waitForTimeout(24)
    }
  }
  async function release() {
    await touch('touchEnd')
    await page.waitForTimeout(650)
  }
  const first = await strip()
  await touch('touchStart', 345)
  await drag(345, 160)
  await capture('sheet-mid-drag', 120)
  const middle = await strip()
  await drag(160, 35)
  await release()
  const second = await strip()
  assert.ok(!first.equals(second), 'The selected tab did not change')
  assert.ok(!first.equals(middle) && !second.equals(middle), 'Tab bar jumped between endpoints')
  await touch('touchStart', 70)
  await drag(70, 355)
  await release()
  assert.ok(first.equals(await strip()), 'Returning did not restore the first tab')
  await touch('touchStart', 330)
  await drag(330, 210)
  await drag(210, 330)
  await release()
  assert.ok(first.equals(await strip()), 'Cancelled drag left the bar between tabs')
  await client.detach()
  assert.ok(requests.slice(start).every(request => request.startsWith('GET ')))
}
