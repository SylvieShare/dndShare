import assert from 'node:assert/strict'

// Synthetic master only. Never send encounter, graph or broadcast operations outside the loopback fixture.
export async function sessionSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('story-master',1800)
  async function patch(endpoint,x,y) {
    const response=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===url+'api/sessions/table/'+endpoint,{timeout:8000})
    await page.mouse.click(x,y)
    const received=await response
    assert.ok(received.ok())
    await page.waitForTimeout(650)
    return received.request().postDataJSON()
  }
  const autosave=page.waitForResponse(r=>r.request().method()==='PATCH'&&
    r.url()===url+'api/sessions/table/graph-nodes/positions',{timeout:10000})
  await page.mouse.move(151,281)
  await page.mouse.down()
  await page.waitForTimeout(740)
  await page.mouse.move(174,436,{steps:18})
  await page.waitForTimeout(200)
  await page.mouse.up()
  await page.waitForTimeout(400)
  const receipt=await autosave
  assert.ok(receipt.ok())
  const moved=receipt.request().postDataJSON()
  assert.equal(moved.level,'chapters')
  assert.equal(moved.positions[0].id,1)
  assert.ok(moved.positions[0].y>50)
  await page.mouse.click(115,142)
  await capture('encounter-ready')
  const roster=await patch('encounter',180,212)
  assert.equal(roster.patches.find(x=>x.path[0]==='combatants').value.length,2)
  const start=await patch('encounter',64,211)
  assert.equal(start.patches.find(x=>x.path[0]==='active').value,true)
  const next=await patch('encounter',156,272)
  assert.equal(next.patches.find(x=>x.path[0]==='turnIndex').value,1)
  await capture('encounter-master')
  const before=requests.length
  await page.goto(url+'#/screen/DEMO')
  await capture('screen-material')
  const calls=requests.slice(before)
  assert.ok(calls.includes('GET /public/sessions/DEMO/presentation'))
  assert.ok(!calls.some(call=>call.includes('/world')||call.includes('/chapters')||call.includes('/inventory')))
}
