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
  await tap(125,740)
  await page.keyboard.insertText('Встречаемся в полночь')
  await page.waitForTimeout(520)
  const endpoint=url+'api/char/courier/interactions'
  let lost
  await page.route(endpoint,async route=>{
    lost=route.request().postData()
    // No server write, so even after history refresh a manual retry is necessary.
    await route.abort('failed')
  },{times:1})
  await tap(68,814)
  await capture('party-pending',1200)
  assert.ok(lost)
  const message=await post('interactions',105,450)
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
  assert.equal(requests.slice(start).filter(s=>!s.startsWith('GET ')).length,2)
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

export async function partyChatPairSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const mail=url+'api/char/courier/interactions'
  const first=requests.length
  const peers=[],sent=[],receipts=[]
  const letter=(id,peer,message)=>({id,type:'chat_message',actorName:peer==='peer'?'Мирра':'Марек',
    createdAt:'2026-12-27T18:24:00Z',data:{senderCharUuid:peer,recipientCharUuid:'courier',message}})
  const a=letter(403,'peer','Встретимся у ворот?'),b=letter(401,'guide','Где карта?')
  const game={id:399,type:'rps_challenge',actorName:'Мирра',data:{senderCharUuid:'peer',recipientCharUuid:'courier',
    senderName:'Мирра',recipientName:'Аврора',senderChoice:'rock',recipientChoice:'scissors',status:'completed',winnerCharUuid:'peer'}}
  await page.route(mail+'/read',route=>{
    assert.equal(route.request().method(),'POST')
    receipts.push(route.request().postDataJSON())
    return route.fulfill({status:204})
  })
  const older=letter(402,'peer','Сегодня вечером')
  await page.route(mail+'?**',route=>{
    assert.equal(route.request().method(),'GET')
    const params=new URL(route.request().url()).searchParams
    assert.equal(params.get('sessionUuid'),'mail')
    const peer=params.get('peer')
    if(peer)peers.push(peer)
    const events=peer==='peer'?[a,older,game]:peer==='guide'?[b]:[b,older,a]
    return route.fulfill({json:{events,hasMore:false}})
  })
  await page.route(mail,route=>{
    assert.equal(route.request().method(),'POST')
    const body=route.request().postDataJSON()
    sent.push(body)
    return route.fulfill({json:{event:{id:500,...body}}})
  })
  async function tap(x,y){
    await page.mouse.click(x,y,{delay:50})
    await page.waitForTimeout(700)
  }
  const ready=page.waitForResponse(r=>r.url().startsWith(mail+'?')&&r.ok())
  await page.goto(url+'#/char/courier')
  await ready
  await page.waitForTimeout(1400)
  await tap(302,41)
  await capture('chat-threads')
  await tap(115,183)
  await capture('chat-peer')
  assert.deepEqual(peers,['peer'])
  assert.deepEqual(receipts,[])
  await tap(90,664)
  assert.deepEqual(receipts,[{sessionUuid:'mail',peerUuid:'peer',throughId:403}])
  await page.mouse.move(174,430)
  await page.mouse.wheel(0,-600)
  await capture('chat-round',1000)
  await page.mouse.wheel(0,600)
  await page.waitForTimeout(900)
  await tap(125,740)
  await page.keyboard.insertText('Только для Мирры')
  await capture('chat-first-draft')
  await tap(332,884)
  await tap(301,41)
  await tap(123,277)
  await capture('chat-second')
  assert.equal(peers.at(-1),'guide')
  await tap(125,740)
  await page.keyboard.insertText('Для Марека')
  await tap(334,884)
  await tap(301,41)
  await tap(117,184)
  await capture('chat-first-return')
  assert.equal(peers.at(-1),'peer')
  await tap(125,740)
  await page.keyboard.press('Control+Enter')
  await capture('chat-first-sent',1300)
  assert.deepEqual(sent.map(row=>[row.recipientCharUuid,row.message]),[['peer','Только для Мирры']])
  await tap(332,884)
  await tap(301,41)
  await tap(123,277)
  await capture('chat-second-return')
  await tap(67,815)
  assert.deepEqual(sent.map(row=>[row.recipientCharUuid,row.message]),[['peer','Только для Мирры'],['guide','Для Марека']])
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),[])
}

export async function chatHistorySmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const root=url+'api/char/courier/'
  const first=requests.length
  const cursors=[]
  let head=100,failAt=null,denied=false
  const letter=id=>({id,type:'chat_message',actorName:'Мирра',createdAt:'2026-12-27T18:24:00Z',
    data:{senderCharUuid:'peer',recipientCharUuid:'courier',message:'Запись №'+id}})
  await page.route(root+'item-transfers',route=>route.fulfill({json:{transfers:[]}}))
  await page.route(root+'interactions?**',route=>{
    assert.equal(route.request().method(),'GET')
    const params=new URL(route.request().url()).searchParams
    if(!params.has('peer'))return route.fulfill({json:{events:[letter(head)]}})
    assert.equal(params.get('peer'),'peer')
    const before=Number(params.get('before'))||null
    cursors.push(before)
    if(denied)return route.fulfill({status:403,json:{error:'No access'}})
    if(failAt!=null && before===failAt){
      failAt=null
      return route.fulfill({status:503,json:{error:'Unavailable'}})
    }
    const last=before==null?head:before-1
    const events=Array.from({length:Math.min(50,last)},(_,i)=>letter(last-i))
    return route.fulfill({json:{events,hasMore:last>50}})
  })
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:40});await page.waitForTimeout(720)}
  const ready=page.waitForResponse(r=>r.url().startsWith(root+'interactions?')&&r.ok())
  await page.goto(url+'#/char/courier')
  await ready
  await page.waitForTimeout(1400)
  await tap(302,41)
  await capture('history-threads',1000)
  const opened=page.waitForResponse(r=>r.url().startsWith(root+'interactions?')&&new URL(r.url()).searchParams.has('peer'),{timeout:8000})
  await tap(142,207)
  await opened
  await capture('history-start',1400)
  assert.deepEqual(cursors,[null])
  await page.mouse.move(165,487)
  await page.mouse.wheel(0,-9200)
  await capture('history-before',1250)
  const region=()=>page.screenshot({clip:{x:23,y:342,width:335,height:280}})
  await tap(118,358)
  await page.mouse.move(1,1)
  await capture('history-overlap',950)
  assert.deepEqual(cursors,[null,51])
  const reading=await region()
  async function refresh(next,name){
    head=next
    await tap(315,815)
    await page.mouse.move(1,1)
    await capture(name,1200)
    assert.ok(reading.equals(await region()),'Refresh moved the visible messages at '+next)
  }
  await refresh(101,'history-one')
  assert.deepEqual(cursors,[null,51,null])
  await refresh(225,'history-gap')
  assert.deepEqual(cursors,[null,51,null,null,176,126])
  await tap(270,666)
  await capture('history-latest',1050)
  assert.ok(!reading.equals(await region()),'Return to latest did not scroll the conversation')
  await page.mouse.move(158,490)
  await page.mouse.wheel(0,-30000)
  await capture('history-oldest',1300)
  assert.deepEqual(cursors,[null,51,null,null,176,126])
  const oldest=await region()
  head=326
  failAt=277
  await tap(315,815)
  await capture('history-interrupted',1050)
  assert.deepEqual(cursors.slice(-2),[null,277])
  assert.ok(oldest.equals(await region()),'Interrupted page replaced the older conversation')
  await tap(315,815)
  await capture('history-restored',1100)
  assert.deepEqual(cursors.slice(-3),[null,277,227])
  assert.ok(oldest.equals(await region()),'Recovery moved the reader')
  denied=true
  await tap(315,815)
  await capture('history-revoked',1100)
  assert.equal(cursors.at(-1),null)
  assert.ok(!oldest.equals(await region()),'Revocation kept a stale conversation')
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),[])
}
