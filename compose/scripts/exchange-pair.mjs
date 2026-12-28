import assert from 'node:assert/strict'
import path from 'node:path'

async function cached(page,user,hero,version){
  const read=()=>page.evaluate(async key=>{
    const get=req=>new Promise((resolve,reject)=>{
      req.onsuccess=()=>resolve(req.result)
      req.onerror=()=>reject(req.error)
    })
    const db=await get(indexedDB.open('dndshare-compose'))
    try{
      const data=await get(db.transaction('records').objectStore('records').get(key))
      return JSON.parse(data??'null')?.sheet
    }finally{db.close()}
  },'account:'+user+':sheet:'+hero)
  let sheet
  const deadline=Date.now()+14000
  do{
    sheet=await read()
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
  const send=(x,y)=>tap(page,x,y)
  const receive=(x,y)=>tap(receiver,x,y)
  const reject=process.argv.includes('--exchange-reject')
  const shot=async label=>receiver.screenshot({path:path.join(output,'exchange-'+(reject?'reject-':'')+label+'.png')})
  const noticeRegion=()=>receiver.screenshot({clip:{x:24,y:827,width:326,height:63}})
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
    const sender=await cached(page,7,'courier',4)
    const recipient=await cached(receiver,8,'peer',1)
    assert.equal(sender.money.amounts[72],4000000001)
    assert.equal(recipient.money.amounts[72],5)
    const baseline=await noticeRegion()
    assert.equal((await other.request.get(url+'api/char/courier')).status(),403)
    await send(302,41)
    await capture('exchange-players')
    await send(199,235)
    await capture('exchange-send',1200)
    const from=url+'api/char/courier',to=url+'api/char/peer'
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
    await page.keyboard.insertText('4000000001')
    await page.waitForTimeout(500)
    await send(121,450)
    await capture('exchange-confirm')
    await send(278,512)
    await capture('exchange-lost',1000)
    await shot('credit')
    assert.ok(!(await noticeRegion()).equals(baseline),'Missing incoming currency notice')
    assert.ok(lost)
    const received=await cached(receiver,8,'peer',2)
    assert.ok(failedRead)
    assert.equal(received.money.amounts[72],4000000006)
    assert.equal((await cached(page,7,'courier',5)).money.amounts[72],0)
    await shot('credited')
    console.log('Both wallets updated after lost reply and failed recipient refresh')
    const [replay]=await Promise.all([
      page.waitForResponse(r=>r.url()===from+'/money-transfers' && r.ok(),{timeout:8000}),send(134,269),
    ])
    assert.equal(replay.request().postData(),lost)
    assert.equal((await (await page.request.get(from)).json()).version,5)
    assert.equal((await (await other.request.get(to)).json()).version,2)
    await page.waitForTimeout(1400)
    await page.mouse.move(170,415)
    await page.mouse.wheel(0,800)
    await page.waitForTimeout(600)
    await page.mouse.wheel(0,800)
    await capture('exchange-stack',900)
    await send(280,438)
    await capture('exchange-stack-confirm')
    const [offer]=await Promise.all([
      page.waitForResponse(r=>r.url()===from+'/item-transfers' && r.request().method()==='POST',{timeout:8500}),
      send(276,508),
    ])
    assert.ok(offer.ok())
    assert.equal(offer.request().postDataJSON().entryUid,'chalk')
    await capture('exchange-sent',1000)
    await shot('incoming')
    assert.ok(!(await noticeRegion()).equals(baseline),'Missing item notice')
    await receive(300,41)
    await shot('inbox')
    await receive(127,190)
    await shot('decision')
    const stacks=values=>values.items.sections.flatMap(section=>section.items)
      .filter(entry=>entry.uid==='chalk').map(entry=>entry.count)
    assert.deepEqual(stacks(await cached(page,7,'courier',6)),[])
    assert.deepEqual(stacks(await cached(receiver,8,'peer',2)),[])
    const resolve=to+'/item-transfers/88/resolve'
    const [answer]=await Promise.all([
      receiver.waitForResponse(r=>r.url()===resolve && r.request().method()==='POST',{timeout:8500}),
      receive(reject?221:121,324),
    ])
    assert.ok(answer.ok())
    assert.equal(answer.request().postDataJSON().decision,reject?'reject':'accept')
    await shot('resolved')
    assert.ok((await noticeRegion()).equals(baseline),'A pending item notice survived the decision')
    assert.deepEqual(stacks(await cached(page,7,'courier',reject?7:6)),reject?[3]:[])
    assert.deepEqual(stacks(await cached(receiver,8,'peer',reject?2:3)),reject?[]:[3])
    const again=await other.request.post(resolve,{data:answer.request().postDataJSON()})
    assert.ok(again.ok())
    assert.deepEqual(await again.json(),await answer.json())
    assert.equal((await (await page.request.get(from)).json()).version,reject?7:6)
    assert.equal((await (await other.request.get(to)).json()).version,reject?2:3)
    assert.equal(requests.filter(r=>r==='POST /char/courier/item-transfers').length,1)
    assert.equal(requests.filter(r=>r==='POST /char/courier/money-transfers').length,2)
    assert.equal((await (await other.request.get(to+'/item-transfers')).json()).transfers.length,0)
    console.log('Stack moved exactly once',reject?'returned':'accepted')
    assert.deepEqual(failures,[])
  }finally{await other.close()}
}
