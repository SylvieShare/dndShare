import assert from 'node:assert/strict'

// Fixed synthetic party. Session receipts are served exclusively by the loopback fixture.
export async function rollSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const memberships=url+'api/char/hero/sessions'
  // Initial membership loading is not a roll preflight. Wait for its actual response.
  const initial=page.waitForResponse(r=>r.url()===memberships && r.ok(),{timeout:15000})
  await page.goto(url+'#/char/hero')
  await (await initial).finished()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(650)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(450)
  }
  let offline=false, preflights=0
  await page.route(memberships, route => {
    preflights++
    return offline ? route.abort('internetdisconnected') : route.continue()
  })
  const first=requests.length
  await tap(111,178)
  await capture('sheet-base-actions')
  await tap(150,430)
  await tap(175,807)
  await capture('sheet-roll-options')
  assert.ok(!requests.slice(first).some(r=>r.startsWith('POST ')))
  assert.equal(preflights,0,'Opening the neighbour must not start a roll')
  const pending=page.waitForResponse(r=>r.request().method()==='POST' &&
    r.url()===url+'api/char/hero/dice-roll',{timeout:8500})
  await tap(330,883)
  const response=await pending
  assert.ok(response.ok())
  assert.equal(preflights,1)
  const body=response.request().postDataJSON()
  assert.equal(body.sessionUuid,'table')
  assert.equal(body.prepared.request.kind,'attack')
  assert.equal(body.prepared.mode,'advantage')
  assert.equal(body.prepared.flat,1)
  assert.ok(body.clientActionId)
  assert.equal((await response.json()).roll.total,15)
  await capture('sheet-roll-result')
  await tap(354,810)
  await tap(150,430)
  offline=true
  await tap(330,883)
  await capture('sheet-local-roll')
  assert.equal(preflights,2)
  await page.unroute(memberships)
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),['POST /char/hero/dice-roll'])
  await page.reload()
  await page.waitForSelector('canvas')
}
