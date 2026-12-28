import assert from 'node:assert/strict'

export async function invitationSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/'
  const target={uuid:'island',name:'Остров бурь',systemName:'DND5e',sourceVersionId:2,rulesVersion:'2024',
    arcName:'Морской путь',chapterNumber:'2',chapterName:'Бухта',description:'Высадка у маяка на закате.'}
  let current={uuid:'table',name:'Маяк на скалах'}
  const joins=[],attached=new Set()
  await page.route(root+'chars',async route=>{
    if(route.request().method()!=='GET')return route.continue()
    const response=await route.fetch()
    const list=await response.json()
    list.sessionsByChar.hero=[current]
    for(const entry of list.chars)if(attached.has(entry.id))list.sessionsByChar[entry.uuid]=[target]
    await route.fulfill({response,json:list})
  })
  await page.route(root+'sessions/island',route=>route.fulfill({json:{
    session:{...target,status:'active'},myRole:'player',myCharUuid:'hero',
    participants:[{charId:27,charUuid:'hero',canOpenSheet:true}]
  }}))
  await page.route(root+'sessions/island/live*',route=>route.fulfill({
    status:200,contentType:'text/event-stream',body:'retry: 30000\n\n'
  }))
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  await page.route(root+'sessions/by-code/ISLAND',route=>route.fulfill({json:target}))
  await page.route(root+'char/hero/sessions',route=>route.fulfill({json:{sessions:[current]}}))
  await page.route(root+'sessions/island/join',route=>{
    const packet=route.request().postDataJSON()
    joins.push(packet)
    if(packet.charId===27){
      current=target
      return route.abort()
    }
    if(joins.length===3)return route.abort()
    attached.add(packet.charId)
    return route.fulfill({status:204})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions')
  await page.waitForSelector('canvas')
  await capture('invite-input',1500)
  await tap(109,93)
  await page.keyboard.insertText('https://dndshare.ru/join/ISLAND?ref=123')
  await page.waitForTimeout(500)
  await capture('invite-code')
  await tap(321,95)
  await capture('invite-roster',1500)
  assert.ok(page.url().endsWith('/join/ISLAND'))
  await tap(144,348)
  await capture('invite-transfer')
  assert.equal(joins.length,0)
  await tap(183,519)
  await capture('invite-cancelled')
  assert.equal(joins.length,0)
  await tap(144,348)
  await tap(278,520)
  await capture('invite-joined',1450)
  assert.deepEqual(joins,[{charId:27,replaceExisting:true,expectedSessionUuid:"table"}])
  assert.ok(page.url().endsWith('/char/hero'))
  await page.goto(url+'#/join/ISLAND')
  await page.waitForTimeout(1500)
  await tap(155,850)
  await capture('invite-create',1500)
  assert.ok(page.url().endsWith('/join/ISLAND?create=1'))
  await tap(288,30)
  await capture('invite-partial')
  const created=page.waitForResponse(r=>r.url()===root+'chars'&&r.request().method()==='POST',{timeout:9000})
  await tap(286,508)
  const response=await created
  assert.ok(response.ok())
  assert.equal(response.request().postDataJSON().sourceVersionId,2)
  const {uuid,charId}=await response.json()
  await capture('invite-new-sheet',1800)
  assert.ok(page.url().endsWith('/char/'+uuid))
  assert.deepEqual(joins[1],{charId,replaceExisting:false})
  assert.equal(joins.length,2)
  assert.equal(requests.filter(r=>r==='POST /chars').length,1)
  await page.goto(url+'#/join/ISLAND?create=1')
  await capture('invite-reopen',1800)
  await tap(288,30)
  const another=page.waitForResponse(r=>r.url()===root+'chars'&&r.request().method()==='POST',{timeout:9000})
  await tap(285,508)
  const second=await (await another).json()
  await capture('invite-recover',1500)
  assert.ok(page.url().endsWith('/join/ISLAND?character='+second.uuid))
  assert.equal(joins.length,3)
  await tap(129,377)
  await capture('invite-recovered',1300)
  assert.equal(joins.length,4)
  assert.deepEqual(joins[2],joins[3])
  assert.equal(joins[3].replaceExisting,false)
  assert.equal(requests.filter(r=>r==='POST /chars').length,2)
  assert.ok(page.url().endsWith('/char/'+second.uuid))
  await page.route(root+'sessions/by-code/NIGHT',route=>route.fulfill({json:{
    ...target,uuid:'night',name:'Ночной город',sourceVersionId:4,systemName:'Cyberpunk',rulesVersion:'RED'}}))
  await page.goto(url+'#/join/NIGHT?create=1')
  await capture('invite-red',1850)
  assert.ok(requests.includes('GET /cyberpunk-red/catalogue'))
  assert.equal(joins.length,4)
  await page.setViewportSize({width:1440,height:940})
  await page.goto(url+'#/join/ISLAND')
  await capture('invite-wide',1500)
  await tap(404,350)
  await capture('invite-existing',1200)
  assert.ok(page.url().endsWith('/char/hero'))
  assert.equal(joins.length,4,'Reopening a member posted another join')
}
