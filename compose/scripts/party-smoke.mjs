import assert from 'node:assert/strict'

// Standalone local player, unread message and pending item from another hero.
export async function partySmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const inbox=page.waitForResponse(r=>r.url().startsWith(url+'api/char/courier/interactions?')&&r.ok())
  await page.goto(url+'#/char/courier')
  await inbox
  await page.waitForTimeout(1400)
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
  await tap(194,137)
  await tap(127,190)
  await capture('party-trade')
  const accepted=await post('item-transfers/81/resolve',124,310)
  assert.equal(accepted.decision,'accept')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(850)
  await tap(302,41)
  await capture('party-message')
  await tap(140,210)
  await capture('party-chat')
  await tap(125,310)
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
  await tap(107,375)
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

export async function coinsSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const inbox=page.waitForResponse(r=>r.url().startsWith(url+'api/char/courier/interactions?')&&r.ok())
  await page.goto(url+'#/char/courier')
  await inbox
  await page.waitForTimeout(1400)
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(650)}
  await tap(302,41)
  await capture('coins-inbox')
  await tap(96,137)
  await capture('coins-players')
  await tap(199,235)
  await capture('coins-offer',1400)
  async function fill(amount){
    await tap(106,396)
    await page.keyboard.press('Control+a')
    await page.keyboard.insertText(amount)
    await page.waitForTimeout(500)
  }
  await fill('4000000002')
  await tap(121,450)
  await capture('coins-overdraft')
  assert.ok(requests.every(r=>r.startsWith('GET ')))
  await fill('4000000001')
  await tap(121,450)
  await capture('coins-confirm')
  await tap(189,508)
  assert.ok(requests.every(r=>r.startsWith('GET ')))
  await tap(121,450)
  const endpoint=url+'api/char/courier'
  const sent=page.waitForResponse(r=>r.url()===endpoint+'/money-transfers'&&r.request().method()==='POST',{timeout:8500})
  await tap(278,512)
  const response=await sent
  assert.ok(response.ok())
  const body=response.request().postDataJSON()
  assert.deepEqual([body.sessionUuid,body.recipientCharUuid,body.currencyId,body.amount],['mail','peer',72,4000000001])
  assert.ok(body.clientActionId)
  const after=await (await page.request.get(endpoint)).json()
  assert.equal(after.data.values.money.amounts[72],0)
  assert.equal(after.version,body.version+1)
  assert.deepEqual(requests.filter(r=>!r.startsWith('GET ')),['POST /char/courier/money-transfers'])
  await capture('coins-sent')
}

// The mail stream has no history. The pending item is known only to the owner's inbox.
export async function partyNoticesSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const endpoint=url+'api/char/courier/item-transfers'
  const first=requests.length
  let reads=0
  await page.route(endpoint,async route=>{
    assert.equal(route.request().method(),'GET')
    const response=await route.fetch()
    const {transfers}=await response.json()
    reads++
    await route.fulfill({json:{transfers:transfers.map(offer=>({...offer,eventId:802,authorUserId:15,
      recipientUserId:7,sessionOwnerUserId:12,entry:{count:3}}))}})
  })
  const ready=page.waitForResponse(r=>r.url()===endpoint && r.ok())
  await page.goto(url+'#/char/courier')
  await ready
  await capture('notice-inbox',1700)
  assert.equal(reads,1)
  await page.mouse.move(154,866)
  // Hover must retain the action past the ten-second transfer deadline.
  await capture('notice-held',10500)
  await page.mouse.click(154,866)
  await capture('notice-events',1400)
  assert.ok(reads>1,'Notice must open and refresh the sheet inbox')
  await page.keyboard.press('Escape')
  await page.mouse.move(1,1)
  await capture('notice-cleared',1150)
  const region=()=>page.screenshot({clip:{x:68,y:800,width:265,height:90}})
  const cleared=await region()
  await page.mouse.click(302,41)
  await page.waitForTimeout(1000)
  await page.keyboard.press('Escape')
  await page.mouse.move(1,1)
  await capture('notice-repeat',1100)
  assert.ok(cleared.equals(await region()),'Reloading pending offers repeated a dismissed card')
  await page.unroute(endpoint)
  await page.goto('about:blank')
  const mail=url+'api/char/courier/interactions'
  const peers=[]
  await page.route(mail+'?**',async route=>{
    const params=new URL(route.request().url()).searchParams
    assert.equal(params.get('sessionUuid'),'mail')
    if(params.get('peer'))peers.push(params.get('peer'))
    const response=await route.fetch()
    const {events}=await response.json()
    await route.fulfill({json:{events:events.map(event=>({...event,recipientUserId:7,authorUserId:15,
      sessionOwnerUserId:12,action:'Новое сообщение'})),hasMore:false}})
  })
  const unread=page.waitForResponse(r=>r.url().startsWith(mail+'?')&&r.ok())
  await page.goto(url+'#/char/courier')
  await unread
  await capture('notice-message',1500)
  assert.deepEqual(peers,[])
  await page.mouse.click(154,866)
  await capture('notice-conversation',1400)
  assert.deepEqual(peers,['peer'])
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),[])
}
