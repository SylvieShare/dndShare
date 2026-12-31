import assert from 'node:assert/strict'
import path from 'node:path'

async function record(page,key){
  return page.evaluate(async key=>{
    const get=req=>new Promise((resolve,reject)=>{
      req.onsuccess=()=>resolve(req.result)
      req.onerror=()=>reject(req.error)
    })
    const db=await get(indexedDB.open('dndshare-compose'))
    try{
      const data=await get(db.transaction('records').objectStore('records').get(key))
      return JSON.parse(data??'null')
    }finally{db.close()}
  },key)
}

async function cached(page,user,hero,version){
  let sheet
  const deadline=Date.now()+14000
  do{
    sheet=(await record(page,'account:'+user+':sheet:'+hero))?.sheet
    if(sheet?.version===version)break
    await page.waitForTimeout(140)
  }while(Date.now()<deadline)
  assert.equal(sheet?.version,version,hero+' did not refresh')
  assert.equal(sheet.userId,user)
  return sheet.data.values
}

export async function exchangePair(page,url,capture,requests,output){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const viewport={width:390,height:915}
  const other=await page.context().browser().newContext({viewport,locale:'ru-RU',extraHTTPHeaders:{'x-test-role':'recipient'}})
  const receiver=await other.newPage()
  const failures=[]
  receiver.on('pageerror',err=>failures.push(err.message))
  const tap=async(view,x,y)=>{await view.mouse.click(x,y,{delay:40});await view.waitForTimeout(670)}
  const reject=process.argv.includes('--exchange-reject')
  const shot=async label=>receiver.screenshot({path:path.join(output,'exchange-'+(reject?'reject-':'')+label+'.png')})
  const open=async(view,id)=>{
    await view.goto('about:blank')
    const connected=view.waitForResponse(r=>r.url().startsWith(url+'api/sessions/mail/live')&&r.ok(),{timeout:15000})
    await view.goto(url+'#/char/'+id)
    await connected
    await view.waitForTimeout(1300)
  }
  try{
    await page.setViewportSize(viewport)
    await Promise.all([open(page,'courier'),open(receiver,'peer')])
    assert.equal((await other.request.get(url+'api/char/courier')).status(),403)
    await playExchange({page,receiver,url,capture,shot,tap,reject,senderId:'courier',recipientId:'peer'})
    assert.equal(requests.filter(r=>r==='POST /char/courier/item-transfers').length,reject?2:1)
    assert.equal(requests.filter(r=>r==='POST /char/courier/money-transfers').length,2)
    assert.deepEqual(failures,[])
  }finally{await other.close()}
}

export async function playExchange({page,receiver,url,capture,shot,tap,reject,senderId,recipientId,whileReserved}){
  const send=(x,y)=>tap(page,x,y)
  const receive=(x,y)=>tap(receiver,x,y)
  const noticeRegion=()=>receiver.screenshot({clip:{x:24,y:827,width:326,height:63}})
  const from=url+'api/char/'+senderId,to=url+'api/char/'+recipientId
  const load=async(view,endpoint)=>{
    const response=await view.request.get(endpoint)
    assert.ok(response.ok(),String(response.status()))
    return response.json()
  }
  const a=await load(page,from),b=await load(receiver,to)
  const sent=n=>cached(page,a.userId,senderId,a.version+n)
  const receivedSheet=n=>cached(receiver,b.userId,recipientId,b.version+n)
  const sender=await sent(0)
  const recipient=await receivedSheet(0)
  assert.equal(sender.money.amounts[72],4000000001)
  assert.equal(recipient.money.amounts[72],5)
  const baseline=await noticeRegion()
  await send(302,41)
  await capture('exchange-players')
  await send(199,235)
  await capture('exchange-send',1200)
  let lost,failedRead=false
  await receiver.route(to,async route=>{
    failedRead=true
    await route.fulfill({status:503,json:{error:'temporary'}})
  },{times:1})
  await page.route(from+'/money-transfers',async route=>{
    lost=route.request().postData()
    const result=await route.fetch()
    assert.ok(result.ok())
    await route.abort('failed')
  },{times:1})
  await send(106,396)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('4000000001',{delay:60})
  await page.waitForTimeout(500)
  await send(121,450)
  await capture('exchange-confirm')
  await send(278,512)
  await capture('exchange-lost',1000)
  assert.ok(lost,'Money transfer was not submitted')
  assert.equal(JSON.parse(lost).amount,4000000001)
  await shot('credit')
  assert.ok(!(await noticeRegion()).equals(baseline),'Missing incoming currency notice')
  const received=await receivedSheet(1)
  assert.ok(failedRead)
  assert.equal(received.money.amounts[72],4000000006)
  assert.equal((await sent(1)).money.amounts[72],0)
  await shot('credited')
  console.log('Both wallets updated after lost reply and failed recipient refresh')
  const [replay]=await Promise.all([
    page.waitForResponse(r=>r.url()===from+'/money-transfers' && r.ok(),{timeout:8000}),send(134,269),
  ])
  assert.equal(replay.request().postData(),lost)
  assert.equal((await load(page,from)).version,a.version+1)
  assert.equal((await load(receiver,to)).version,b.version+1)
  await page.waitForTimeout(1400)
  await page.mouse.move(170,415)
  await page.mouse.wheel(0,800)
  await page.waitForTimeout(600)
  await page.mouse.wheel(0,800)
  await capture('exchange-stack',900)
  await send(280,438)
  await capture('exchange-stack-confirm')
  const endpoint=from+'/item-transfers'
  const response=()=>page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='POST',{timeout:8500})
  let offer,original
  if(reject){
    const intercept=async route=>{
      if(route.request().method()!=='POST')return route.fallback()
      original=route.request().postData()
      offer=await route.fetch()
      await route.abort('failed')
    }
    await page.route(endpoint,intercept)
    try{
      await Promise.all([
        page.waitForEvent('requestfailed',{predicate:r=>r.url()===endpoint && r.method()==='POST',timeout:8500}),
        send(276,508),
      ])
    }finally{await page.unroute(endpoint,intercept)}
  }else{
    const [submitted]=await Promise.all([response(),send(276,508)])
    offer=submitted
    original=offer.request().postData()
  }
  assert.ok(offer.ok())
  assert.equal(JSON.parse(original).entryUid,'chalk')
  await capture('exchange-sent',1000)
  await shot('incoming')
  assert.ok(!(await noticeRegion()).equals(baseline),'Missing item notice')
  await receive(300,41)
  await shot('inbox')
  await receive(127,190)
  await shot('decision')
  const {transfer}=await offer.json()
  assert.ok(transfer.id>0)
  const stacks=values=>values.items.sections.flatMap(section=>section.items)
    .filter(entry=>entry.override?.name==='Мел').map(entry=>[entry.uid,entry.count])
  assert.deepEqual(stacks(await sent(2)),[])
  assert.deepEqual(stacks(await receivedSheet(1)),[])
  await whileReserved?.(transfer)
  const resolve=to+'/item-transfers/'+transfer.id+'/resolve'
  const [answer]=await Promise.all([
    receiver.waitForResponse(r=>r.url()===resolve && r.request().method()==='POST',{timeout:8500}),
    receive(reject?221:121,324),
  ])
  assert.ok(answer.ok())
  assert.equal(answer.request().postDataJSON().decision,reject?'reject':'accept')
  await shot('resolved')
  assert.ok((await noticeRegion()).equals(baseline),'A pending item notice survived the decision')
  assert.deepEqual(stacks(await sent(reject?3:2)),reject?[['chalk',3]]:[])
  assert.deepEqual(stacks(await receivedSheet(reject?1:2)),reject?[]:[['transfer-'+transfer.id,3]])
  if(reject){
    // Restart after the recipient returned the stack. The sender still owns the original command.
    const connected=page.waitForResponse(r=>r.url().includes('/live')&&r.ok(),{timeout:20000})
    await page.reload({waitUntil:'domcontentloaded'})
    await connected
    await capture('exchange-reloaded',1500)
    const body=JSON.parse(original)
    const key='account:'+a.userId+':exchange:'+body.sessionUuid+':'+senderId
    assert.deepEqual((await record(page,key))?.body,body)
    await send(134,174)
    await capture('exchange-recovery',1000)
    const [retry]=await Promise.all([response(),send(302,873)])
    assert.ok(retry.ok())
    assert.equal(retry.request().postData(),original)
    const receipt=(await retry.json()).transfer
    assert.equal(receipt.id,transfer.id)
    assert.equal(receipt.status,'rejected')
    await capture('exchange-recovered',1000)
    assert.equal(await record(page,key),null,'Resolved offer still blocks the next transfer')
    assert.deepEqual(stacks(await sent(3)),[['chalk',3]])
  }
  const again=await receiver.request.post(resolve,{data:answer.request().postDataJSON()})
  assert.ok(again.ok())
  assert.deepEqual(await again.json(),await answer.json())
  assert.equal((await load(page,from)).version,a.version+(reject?3:2))
  assert.equal((await load(receiver,to)).version,b.version+(reject?1:2))
  assert.equal((await load(receiver,to+'/item-transfers')).transfers.length,0)
  console.log('Stack moved exactly once',reject?'returned':'accepted')
}

export async function roundPair(page,url,capture,requests,output){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const viewport={width:390,height:915}
  const other=await page.context().browser().newContext({viewport,locale:'ru-RU',extraHTTPHeaders:{'x-test-role':'recipient'}})
  const receiver=await other.newPage()
  const failures=[]
  receiver.on('pageerror',err=>failures.push(err.message))
  receiver.on('response',r=>{if(r.status()>=400)failures.push(r.status()+' '+r.url())})
  const tap=async(view,x,y)=>{await view.mouse.click(x,y,{delay:40});await view.waitForTimeout(800)}
  const shot=async label=>receiver.screenshot({path:path.join(output,'round-'+label+'.png')})
  const open=async(view,id)=>{
    await view.goto('about:blank')
    const connected=view.waitForResponse(r=>r.url().startsWith(url+'api/sessions/mail/live')&&r.ok(),{timeout:15000})
    await view.goto(url+'#/char/'+id)
    await connected
    await view.waitForTimeout(1600)
  }
  try{
    await page.setViewportSize(viewport)
    await Promise.all([open(page,'courier'),open(receiver,'peer')])
    await playRounds({page,receiver,url,capture,shot,tap,senderId:'courier',receiverId:'peer',sessionId:'mail'})
    assert.equal(requests.filter(r=>r==='POST /char/courier/interactions').length,4)
    assert.deepEqual(failures,[])
  }finally{await other.close()}
}

// Exercise the same controls on the local simulator and the release with PostgreSQL.
export async function playRounds({page,receiver,url,capture,shot,tap,senderId,receiverId,sessionId,checkHidden=async()=>{}}){
  await tap(page,302,41)
  await capture('round-players')
  const historyReady=page.waitForResponse(r=>r.ok()&&r.url()===url+'api/char/'+senderId+
    '/interactions?sessionUuid='+sessionId+'&peer='+receiverId,{timeout:10000})
  await Promise.all([historyReady,tap(page,280,235)])
  // Allow the sheet to resize from the loading state after the first history response.
  await page.waitForTimeout(450)
  await capture('round-new')
  let roundId=0
  async function post(view,id,action,x,y){
    const path=url+'api/char/'+id+'/interactions'+(action?'/'+roundId+'/resolve':'')
    const ready=view.waitForResponse(r=>r.request().method()==='POST'&&r.url()===path,{timeout:5000})
    await tap(view,x,y)
    const res=await ready
    assert.ok(res.ok(),String(res.status()))
    const body=res.request().postDataJSON()
    if(action)assert.deepEqual(body,{decision:action})
    else {
      assert.equal(body.sessionUuid,sessionId)
      assert.equal(body.type,'rps_challenge')
      assert.equal(body.recipientCharUuid,receiverId)
      assert.ok(body.clientActionId)
    }
    const {event}=await res.json()
    if(action)assert.equal(event.id,roundId)
    else {
      assert.ok(event.id>roundId)
      roundId=event.id
    }
    return event
  }
  const invite=await post(page,senderId,null,93,755)
  assert.equal(invite.data.status,'pending')
  await capture('round-pending')
  await shot('inbox')
  await tap(receiver,136,864)
  await shot('invite')
  const accepted=await post(receiver,receiverId,'accept',82,701)
  assert.equal(accepted.data.status,'choosing')
  await capture('round-choose')
  await shot('choose-other')
  const first=await post(page,senderId,'rock',74,678)
  assert.equal(first.data.status,'choosing')
  assert.equal(first.data.senderReady,true)
  assert.ok(!('senderChoice' in first.data)&&!('recipientChoice' in first.data))
  const history=async(view,id,peer)=>(await (await view.request.get(url+'api/char/'+id+
    '/interactions?sessionUuid='+sessionId+'&peer='+peer)).json()).events
  const visible=await history(receiver,receiverId,senderId)
  assert.equal(visible.length,1)
  assert.ok(!('senderChoice' in visible[0].data))
  await checkHidden(roundId)
  await capture('round-wait')
  await shot('opponent-ready')
  const done=await post(receiver,receiverId,'scissors',194,678)
  assert.equal(done.data.status,'completed')
  assert.equal(done.data.winnerCharUuid,senderId)
  assert.deepEqual(await history(page,senderId,receiverId),[done])
  assert.deepEqual(await history(receiver,receiverId,senderId),[done])
  await capture('round-result')
  await shot('result-other')
  const resultCard=view=>view.screenshot({clip:{x:18,y:602,width:354,height:115}})
  const won=await resultCard(page)
  assert.ok(won.equals(await resultCard(receiver)),'Players see different result cards')
  async function rematch(){
    const next=await post(page,senderId,null,57,757)
    assert.equal(next.data.status,'pending')
    assert.equal((await post(receiver,receiverId,'accept',86,699)).data.status,'choosing')
  }
  await rematch()
  await post(receiver,receiverId,'paper',318,680)
  const draw=await post(page,senderId,'paper',317,677)
  assert.equal(draw.data.status,'completed')
  assert.ok(!draw.data.winnerCharUuid)
  await capture('round-draw')
  const drawn=await resultCard(page)
  assert.ok(!drawn.equals(won),'Result did not change after a draw')
  assert.ok(drawn.equals(await resultCard(receiver)),'Players see different draw cards')
  await rematch()
  await post(receiver,receiverId,'rock',74,679)
  const declined=await post(receiver,receiverId,'decline',107,759)
  assert.equal(declined.data.status,'declined')
  assert.ok(!('recipientChoice' in declined.data))
  await capture('round-declined')
  await rematch()
  await post(page,senderId,'paper',316,679)
  const cancelled=await post(page,senderId,'cancel',86,759)
  assert.equal(cancelled.data.status,'cancelled')
  assert.ok(!('senderChoice' in cancelled.data))
  await capture('round-cancelled')
  const result=await history(receiver,receiverId,senderId)
  assert.deepEqual(result.map(e=>e.data.status),['cancelled','declined','completed','completed'])
}
