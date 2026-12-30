import assert from 'node:assert/strict'

// One synthetic hero and one GM. The local API records the receipt before the
// connection breaks. A reload must preserve both the spent dose and command.
export async function potionsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const session=url+'api/sessions/table'
  const hero=url+'api/char/elixir'
  const self=hero+'/usable-use'
  const role=async r=>{
    const party=await (await page.request.get(session)).json()
    assert.equal(party.myRole,'gm')
    assert.equal(party.participants.filter(row=>row.charUuid==='elixir').length,1)
    await r.fulfill({json:{...party,myRole:'player',myCharUuid:'elixir'}})
  }
  async function tap(x,y){
    await page.mouse.click(x,y,{delay:65})
    await page.waitForTimeout(540)
  }
  async function post(path,x,y) {
    const done=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===path,{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return [result.request().postDataJSON(),await result.json()]
  }
  async function reload() {
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1750)
  }
  async function open(){
    await tap(238,179)
    await tap(58,398)
    await tap(139,508)
    await page.waitForTimeout(560)
  }
  async function status(count,hp){
    const sheet=await (await page.request.get(hero)).json()
    const values=sheet.data.values
    assert.equal(values.items.sections[0].items.find(r=>r.uid==='tonic')?.count,count)
    assert.equal(values.hp.current,hp)
    return sheet.version
  }
  const first=requests.length
  await page.route(session,role)
  try {
    await page.goto(url+'#/char/elixir?session=expired')
    await reload()
    await open()
    await capture('tonic-expired')
    assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')||row.startsWith('GET /sessions/table')),[])
    await status(3,21)
    await page.goto('about:blank')
    await page.goto(url+'#/char/elixir')
    await reload()
    const version=await status(3,21)
    await open()
    await tap(153,345)
    await capture('tonic-options')
    assert.ok(requests.slice(first).every(call=>call.startsWith('GET ')))
    let sent
    await page.route(self,async r=>{
      sent=r.request().postDataJSON()
      const response=await r.fetch()
      assert.ok(response.ok())
      await r.abort('failed')
    },{times:1})
    await tap(268,690)
    await capture('tonic-lost')
    assert.equal(sent.entryUid,'tonic')
    assert.equal(sent.optionKey,'heal')
    assert.equal(sent.version,version)
    assert.ok(sent.clientActionId)
    assert.equal(await status(2,27),version+1)
    await reload()
    const [replay,receipt]=await post(self,333,174)
    assert.deepEqual(replay,sent)
    assert.deepEqual(receipt.result.healing.dice,[2,3])
    assert.equal(await status(2,27),version+1)
    await capture('tonic-receipt')
    await tap(288,537)
    await open()
    await tap(172,391)
    await tap(148,563)
    await capture('tonic-recipient')
    const [offer,accepted]=await post(hero+'/item-transfers',247,724)
    assert.equal(offer.optionKey,'shield')
    assert.equal(offer.purpose,'use')
    assert.equal(offer.recipientCharUuid,'dm')
    assert.equal(offer.sessionUuid,'table')
    assert.equal(offer.version,version+1)
    assert.notEqual(offer.clientActionId,sent.clientActionId)
    assert.equal(accepted.transfer.status,'pending')
    assert.ok(!accepted.transfer.applicationResult)
    assert.equal(await status(1,27),version+2)
    await capture('tonic-reserved')
  } finally {await page.unroute(session,role)}

  await page.goto(url+'#/sessions/table?view=events')
  await reload()
  await capture('tonic-master')
  await tap(104,476)
  await capture('tonic-targets')
  assert.ok(requests.slice(first).includes('GET /sessions/table/application-targets'))
  const [decision,receipt]=await post(session+'/events/610/application',158,496)
  assert.deepEqual(decision,{decision:'accept',target:{kind:'npc',npcUid:'npc-1',encounterId:72}})
  assert.equal(receipt.transfer.applicationResult.temporaryHp.applied,3)
  assert.equal(receipt.transfer.applicationResult.temporaryHp.total,5)
  await status(1,27)
  await capture('tonic-applied')
  assert.equal(requests.slice(first).filter(s=>s==='POST /char/elixir/usable-use').length,2)
  assert.equal(requests.slice(first).filter(s=>s==='POST /char/elixir/item-transfers').length,1)
  assert.ok(!requests.slice(first).some(s=>s==='PATCH /char/elixir/data'))
}
