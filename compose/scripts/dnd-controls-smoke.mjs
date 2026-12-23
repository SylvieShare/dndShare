import assert from 'node:assert/strict'

// These actions only target the dedicated synthetic sheet, never a real session.
export async function dndControlsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/challenge')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(3000)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:55})
    await page.waitForTimeout(460)
  }
  async function write(path,x,y) {
    const done=page.waitForResponse(r=>r.request().method()!=='GET'&&r.url()===url+'api/char/challenge/'+path,{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  async function close() {
    await page.keyboard.press('Escape')
    await page.waitForTimeout(480)
  }
  await tap(171,51)
  await capture('health-zero')
  const hp=await write('data',348,315)
  assert.equal(hp.patches.find(r=>r.path.join('.')==='values.hp.current')?.value,1)
  await close()
  await tap(363,112)
  await tap(121,876)
  await capture('effect-offer')
  const save=await write('dice-roll',305,355)
  assert.equal(save.prepared.request.kind,'saving_throw')
  assert.equal(save.statusSave.dc,12)
  assert.deepEqual(save.statusSave.success,[])
  assert.deepEqual(save.statusSave.failure,save.statusSave.before)
  await capture('effect-result')
  await close()
  await page.goto(url+'#/char/challenge?tab=inventory')
  await page.waitForTimeout(1000)
  await tap(151,243)
  await tap(240,698)
  await tap(330,648)
  await tap(60,697)
  await tap(150,644)
  await capture('wallet-calculate')
  const wallet=await write('data',311,811)
  assert.equal(wallet.patches[0].value,57)
  assert.equal(wallet.patches[0].path.join('.'),'values.money.amounts.3')
  await close()
  await tap(60,397)
  await capture('tool-dialog')
  await tap(136,560)
  await capture('tool-offer')
  const tool=await write('dice-roll',284,669)
  assert.equal(tool.prepared.request.targetUid,'chalk')
  assert.equal(tool.prepared.request.eventData.toolUid,'chalk')
  assert.equal(requests.filter(r=>r==='POST /char/challenge/dice-roll').length,2)
  await close()
}
