import assert from 'node:assert/strict'

// Fixed phone viewport and loopback synthetic accounts. No real player or production session.
export async function systemSmoke(page, url, capture) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url + '#/chars/new?system=cyberpunk-red')
  await capture('new-runner',1300)
  await page.goto(url + '#/chars/new?system=vtm-v20')
  await capture('new-vampire')
  await page.goto(url + '#/char/night')
  await capture('vampire')
  const health = page.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===url+'api/char/night/data',{timeout:6000})
  await page.mouse.click(274,499)
  const patch = await health
  assert.equal(patch.status(),200)
  const wound = patch.request().postDataJSON().patches.find(p=>p.path.join('.')==='values.health')
  assert.equal(wound.value[0],'bashing')
  await page.goto(url + '#/char/runner')
  // Returning from another section restores its scroll and tab. Explicitly
  // open the overview before exercising the resource controls.
  await page.waitForTimeout(900)
  await page.mouse.click(43,102)
  await capture('runner')
  const life=async amount=>{
    await page.mouse.click(194,204)
    await capture('runner-health-input',500)
    await page.mouse.click(130,432)
    await page.keyboard.press('Control+a')
    await page.keyboard.type(String(amount),{delay:55})
    await capture('runner-health-proposed',470)
    const result=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===url+'api/char/runner/data',{timeout:8500})
    await page.mouse.click(276,532)
    const sent=await result
    assert.ok(sent.ok())
    const edits=sent.request().postDataJSON().patches
    assert.equal(edits.length,1)
    assert.deepEqual(edits[0].path,['values','health','current'])
    assert.equal(edits[0].value,amount)
    await page.waitForTimeout(760)
  }
  await life(19)
  await capture('runner-resource')
  await life(40)
  await page.mouse.click(123,99)
  await capture('runner-skills',1200)
  await page.mouse.click(337,583,{delay:65})
  await capture('runner-check',550)
  await page.mouse.click(303,431)
  await page.waitForTimeout(340)
  const roll = page.waitForResponse(r=>r.request().method()==='POST' && r.url()===url+'api/char/runner/red-roll',{timeout:7000})
  await page.mouse.click(278,576)
  const receipt = await roll
  assert.equal(receipt.status(),200)
  const command = receipt.request().postDataJSON()
  assert.equal(command.skillUid,'eye')
  assert.equal(command.luck,1)
  assert.ok(command.actionId)
  await capture('runner-result')
  await page.mouse.click(278,517)
}
