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

  // Mouse down highlights the cell without selecting it until mouse up.
  const body = () => page.screenshot({clip: {x: 25, y: 220, width: 325, height: 190}})
  const initialBody = await body()
  await page.mouse.move(102, 175)
  await page.waitForTimeout(180)
  const hovered = await strip()
  await page.mouse.down()
  await page.waitForTimeout(150)
  assert.ok(!hovered.equals(await strip()), 'The held tab has no press feedback')
  await capture('sheet-tab-pressed', 0)
  await page.mouse.move(244, 211)
  await page.mouse.up()
  await page.waitForTimeout(220)
  assert.ok(initialBody.equals(await body()), 'Dragging off a tab committed an unintended click')

  await page.mouse.click(292, 175)
  await page.mouse.move(388, 95)
  await capture('sheet-far-transition', 90)
  await page.waitForTimeout(500)
  assert.ok(!initialBody.equals(await body()), 'A distant click did not select its page')
  await capture('sheet-far-tab', 0)
  await page.mouse.click(38, 175)
  await page.mouse.move(388, 95)
  await page.waitForTimeout(620)
  await capture('sheet-far-return', 0)
  assert.ok(initialBody.equals(await body()), 'Returning from a distant tab did not restore the page')
  // A tab owns its scroll position, even when the pager disposes and restores it.
  await page.mouse.move(260,495)
  await page.mouse.wheel(0,3200)
  await page.waitForTimeout(700)
  const bottom=await body()
  assert.ok(!bottom.equals(initialBody),'Stats did not scroll')
  await page.mouse.wheel(0,240)
  await page.waitForTimeout(100)
  assert.ok(bottom.equals(await body()),'Unexpected stretch at the bottom of stats')
  await page.waitForTimeout(620)
  assert.ok(bottom.equals(await body()),'Delayed overscroll after releasing stats')
  await page.mouse.click(104,175)
  await page.mouse.move(388,95)
  await capture('sheet-neighbour',700)
  assert.ok(!bottom.equals(await body()),'Neighbour did not open')
  await page.mouse.click(28,175)
  await page.mouse.move(388,95)
  await capture('sheet-scroll-return',740)
  assert.ok(bottom.equals(await body()),'Stats lost their scroll position')
  // The Wisdom save is now in the middle of the viewport. The popup must sit
  // immediately below it, even after the pager has reused the stats page.
  const region=y=>page.screenshot({clip:{x:50,y,width:192,height:26}})
  const above=await region(320)
  const below=await region(474)
  await page.mouse.click(326,426)
  await page.mouse.move(388,95)
  await capture('sheet-save-after-scroll',650)
  assert.ok(above.equals(await region(320)),'The scrolled save menu covered the rows above its cell')
  assert.ok(!below.equals(await region(474)),'The scrolled save menu did not open below its cell')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(370)
  assert.ok(below.equals(await region(474)),'Closing the save menu moved the sheet')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2200)
  const beforeFocus=await strip()
  for(let i=0;i<24;i++){
    await page.keyboard.press('Tab')
    await page.waitForTimeout(200)
    if(!beforeFocus.equals(await strip())) break
  }
  assert.ok(!beforeFocus.equals(await strip()),'Could not reach the tab strip by keyboard')
  const go=async key=>{
    await page.keyboard.press(key)
    await page.waitForTimeout(730)
    return body()
  }
  const stats=await go('Home')
  const weapons=await go('ArrowRight')
  assert.ok(!weapons.equals(stats),'Right arrow did not open weapons')
  const battle=await go('End')
  assert.ok(!battle.equals(weapons) && !battle.equals(stats),'End did not open combat')
  await capture('sheet-keyboard-combat',0)
  assert.ok(stats.equals(await go('Home')),'Home did not restore stats')
  assert.ok(battle.equals(await go('ArrowLeft')),'Left arrow did not wrap to combat')
  assert.ok(stats.equals(await go('ArrowRight')),'Right arrow did not wrap to stats')
  assert.ok(requests.slice(start).every(request => request.startsWith('GET ')))
  assert.ok(!requests.slice(start).includes('GET /char/hero/concentration'),
    'Switching to weapons or combat must not fetch concentration for a hidden spellbook')
}
