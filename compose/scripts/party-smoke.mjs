import assert from 'node:assert/strict'

// Standalone local player, unread message and pending item from another hero.
export async function partySmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/courier')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:70})
    await page.waitForTimeout(620)
  }
  async function post(path,x,y) {
    const done=page.waitForResponse(r=>r.request().method()==='POST' &&
      r.url()===url+'api/char/courier/'+path,{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  const start=requests.length
  await tap(302,41)
  await capture('party-notifications')
  assert.ok(requests.includes('GET /char/courier/item-transfers'))
  assert.ok(requests.includes('GET /char/courier/interactions'))
  assert.ok(requests.includes('GET /sessions/mail/live'))
  assert.ok(requests.slice(start).every(r=>r.startsWith('GET ')))
  await tap(127,449)
  await capture('party-trade')
  const accepted=await post('item-transfers/81/resolve',124,534)
  assert.equal(accepted.decision,'accept')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(850)
  await tap(302,41)
  await capture('party-message')
  await tap(140,466)
  await capture('party-chat')
  await tap(125,407)
  await page.keyboard.insertText('Встречаемся в полночь')
  await page.waitForTimeout(520)
  const endpoint=url+'api/char/courier/interactions'
  let lost
  await page.route(endpoint,async route=>{
    lost=route.request().postData()
    const result=await route.fetch()
    assert.ok(result.ok())
    await route.abort('failed')
  },{times:1})
  await tap(107,482)
  await capture('party-pending',1200)
  assert.ok(lost)
  const message=await post('interactions',128,239)
  assert.equal(JSON.stringify(message),lost)
  await capture('party-sent',1000)
  const server=await page.evaluate(async url=> {
    const get=path=>fetch(url+'api/char/courier'+path).then(r=>r.json())
    const chat=await get('/interactions?sessionUuid=mail&peer=peer')
    const sheet=await get('')
    return {
      total:chat.events.filter(e=>e.data.senderCharUuid==='courier').length,
      items:sheet.data.values.items.sections[0].items.map(row=>row.uid)
    }
  },url)
  assert.equal(server.total,1)
  assert.deepEqual(server.items,['chalk','rope','map'])
  assert.equal(message.message,'Встречаемся в полночь')
  assert.equal(message.recipientCharUuid,'peer')
  assert.equal(message.sessionUuid,'mail')
  assert.ok(message.clientActionId)
  assert.equal(requests.slice(start).filter(s=>!s.startsWith('GET ')).length,3)
  await page.reload()
  await page.waitForSelector('canvas')
}
