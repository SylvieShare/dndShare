import assert from 'node:assert/strict'

// Standalone local actor. Ending an effect is part of the d20 operation.
// Publishing a formula result is a separate choice and never repeats the dice.
export async function effectsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const actor=url+'api/char/veiled'
  const events=url+'api/sessions/table/events'
  const first=requests.length
  const posts=()=>requests.slice(first).filter(row=>!row.startsWith('GET '))
  const reload=async()=>{
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions' && r.ok())
    await page.reload()
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1400)
  }
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:65})
    await page.waitForTimeout(560)
  }
  const get=async()=> (await (await page.request.get(actor)).json()).data.values
  await page.goto(url+'#/char/veiled')
  await reload()
  const original=await get()
  await tap(103,178)
  await tap(99,421)
  await capture('effect-end-offer')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(440)
  assert.deepEqual(posts(),[])
  assert.deepEqual((await get()).states,original.states)
  await tap(99,421)
  const sent=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===actor+'/dice-roll',{timeout:8500})
  await tap(322,884)
  const response=await sent
  assert.ok(response.ok())
  const body=response.request().postDataJSON()
  assert.equal(body.prepared.request.kind,'attack')
  assert.deepEqual(body.patches.map(p=>p.path),[['values','states']])
  assert.deepEqual(body.before[0].value,original.states)
  const [next]=body.patches[0].value
  assert.equal(next.effect_id,191)
  assert.equal(next.source.item_id,190)
  assert.ok(next.uid)
  await capture('effect-end-result')
  assert.deepEqual((await get()).states,[next])
  await tap(355,807)
  await tap(149,176)
  await page.mouse.move(222,671)
  await page.mouse.wheel(0,1050)
  await capture('effect-spells',1300)
  await tap(115,790)
  await capture('effect-active-spell')
  await tap(322,884)
  await capture('effect-private-result')
  await tap(128,852)
  await capture('effect-details')
  assert.deepEqual(posts(),['POST /char/veiled/dice-roll'])
  const payloads=[]
  const interrupt=async route=>{
    if (route.request().method()!=='POST') return route.continue()
    const saved=await route.fetch()
    assert.ok(saved.ok())
    payloads.push(route.request().postDataJSON())
    if (payloads.length===1) return route.abort()
    return route.fulfill({response:saved})
  }
  await page.route(events,interrupt)
  try {
    await tap(140,543)
    await capture('effect-lost-ack')
    assert.equal(payloads.length,1)
    const published=payloads[0]
    assert.equal(published.actorCharUuid,'veiled')
    assert.equal(published.data.castId,'b941ba17-b445-4fee-ad36-c815ea7832db')
    assert.equal(published.data.entryKey,'spark')
    assert.equal(published.data.damageRoll,true)
    assert.equal(published.data.source.itemId,96)
    assert.equal(published.data.result.expression,'1d6')
    assert.ok(published.data.result.total>=1 && published.data.result.total<=6)
    await reload()
    await capture('effect-recover')
    await tap(135,242)
    await capture('effect-confirmed')
    assert.equal(payloads.length,2)
    assert.deepEqual(payloads[0],payloads[1])
    const timeline=(await (await page.request.get(events)).json()).events
    assert.equal(timeline.filter(e=>e.clientActionId===published.clientActionId).length,1)
    assert.deepEqual((await get()).spells,original.spells)
    assert.deepEqual((await get()).states,[next])
    assert.deepEqual(posts(),['POST /char/veiled/dice-roll','POST /sessions/table/events','POST /sessions/table/events'])
  } finally {await page.unroute(events,interrupt)}
  await tap(149,177)
  await page.mouse.move(222,671)
  await page.mouse.wheel(0,1050)
  await page.waitForTimeout(1000)
  await tap(114,489)
  await capture('effect-save-menu')
  await tap(152,694)
  await capture('effect-save-dialog')
  assert.equal(posts().length,3)
  const announced=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===events,{timeout:8500})
  await tap(277,568)
  const notice=(await announced).request().postDataJSON()
  assert.equal(notice.type,'spell_used')
  assert.equal(notice.data.source.itemId,192)
  assert.equal(notice.data.entryKey,'maze')
  assert.equal(notice.data.savingThrow.ability,4)
  assert.equal(notice.data.savingThrow.dc,12)
  assert.equal(notice.data.savingThrow.condition,'У двери')
  for(const field of ['damageRoll','castId','result'])assert.ok(!(field in notice.data))
  assert.deepEqual((await get()).spells,original.spells)
  await capture('effect-save-announced')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  assert.equal(posts().length,4)
}
