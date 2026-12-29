import assert from 'node:assert/strict'

// RED mutations are local to the synthetic character in fixture-api.mjs.
export async function redSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url+'#/char/runner')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:50})
    await page.waitForTimeout(430)
  }
  async function change(x,y) {
    const done = page.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===url+'api/char/runner/data',{timeout:8500})
    await tap(x,y)
    const result = await done
    assert.ok(result.ok())
    const body = result.request().postDataJSON()
    assert.ok(body.mutationId)
    await page.waitForTimeout(380)
    return Object.fromEntries(body.patches.map(p=>[p.path.join('.'),p.value]))
  }
  async function section(x,tab) {
    await tap(x,105)
    await page.waitForURL(url+'#/char/runner?tab='+tab,{timeout:5000})
    await capture('red-desktop-'+tab,450)
  }
  await section(820,'inventory')
  await tap(189,323)
  await capture('red-buy-list')
  await tap(644,568)
  await capture('red-purchase')
  const purchase=await change(934,624)
  assert.equal(purchase['values.economy'].cashEb,450)
  assert.equal(purchase['values.inventory'].entries.at(-1).key,'clothing-jacket')
  await section(977,'roles')
  await tap(225,606)
  await capture('red-advance')
  const rank=await change(803,535)
  assert.equal(rank['values.roles'][0].rank,5)
  assert.equal(rank['values.progression'].ipAvailable,300)
  assert.equal(rank['values.progression'].ipSpent,300)
  await section(710,'netrunning')
  await tap(341,469)
  await capture('red-program-choice')
  const deck=await change(390,569)
  assert.equal(deck['values.netrunning'].loadedPrograms[0].entryUid,'soft')
  const linked=await change(221,358)
  assert.equal(linked['values.netrunning'].connected,true)
  assert.equal(linked['values.netrunning'].actionsRemaining,2)
  await capture('red-program')
  await section(576,'cyberware')
  await tap(317,281)
  await capture('red-select-implant')
  await tap(315,480)
  await capture('red-implant')
  const implant=await change(920,638)
  assert.equal(implant['values.economy'].cashEb,350)
  assert.equal(implant['values.cyberware'].installations.at(-1).key,'cyberware-light-tattoo')
  assert.equal(implant['values.humanity'].adjustments.at(-1).value,0)
  assert.ok(requests.includes('GET /cyberpunk-red/catalogue'))
}
