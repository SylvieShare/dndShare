import assert from 'node:assert/strict'

// Both actors live only on the smoke server. A resize must preserve
// uncommitted input without writing it until the dialog is confirmed.
export async function tabletSmoke(page,base,capture,requests) {
  assert.equal(new URL(base).hostname,'127.0.0.1')
  await page.setViewportSize({width:834,height:1100})
  await page.goto(base+'#/char/runner')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('tablet-start',1800)
  const sleep=ms=>page.waitForTimeout(ms)
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:65});await sleep(550)}
  const size=async(width,height)=>{await page.setViewportSize({width,height});await sleep(960)}
  const ep=base+'api/char/runner/data'
  const sent=()=>requests.filter(row=>row==='PATCH /char/runner/data').length
  await tap(117,271)
  await capture('tablet-number',420)
  await tap(375,530)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('18',{delay:95})
  await capture('tablet-before',500)
  await size(390,915)
  await capture('tablet-rotated',260)
  assert.equal(sent(),0)
  const saved=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===ep,{timeout:8500})
  await tap(274,530)
  const result=await saved
  assert.ok(result.ok())
  assert.equal(sent(),1)
  const edits=result.request().postDataJSON().patches
  assert.equal(edits.length,1)
  assert.equal(edits[0].value,18)
  assert.deepEqual(edits[0].path,['values','health','current'])
  await sleep(1250)
  await size(834,1100)
  await capture('tablet-saved',330)
  await tap(365,270)
  await capture('tablet-humanity',350)
  await page.keyboard.press('Escape')
  await sleep(500)
  await tap(615,270)
  await capture('tablet-luck',350)
  await page.keyboard.press('Escape')
  await sleep(500)
  assert.equal(sent(),1)
  await page.goto(base+'#/char/night')
  await capture('tablet-v20',1600)
  const v20=page.waitForResponse(r=>r.request().method()==='PATCH'&&
    r.url()===base+'api/char/night/data',{timeout:8500})
  await tap(789,746)
  const changed=await v20
  assert.ok(changed.ok())
  const patch=changed.request().postDataJSON().patches
  assert.equal(patch.length,1)
  assert.deepEqual(patch[0].path,['values','health'])
  assert.equal(patch[0].value[0],'bashing')
  await capture('tablet-v20-saved',550)
}
