import assert from 'node:assert/strict'

// Scope mutations to the in-memory session. The visitor calendar is separately checked in ScheduleTest.
export async function diarySmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(475)}
  await page.goto(url+'#/sessions/table')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1750)
  async function response(path,method,x,y) {
    const received = page.waitForResponse(r=>r.request().method()===method && r.url()===url+'api/'+path,{timeout:8500})
    await tap(x,y)
    const result = await received
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  await tap(135,480)
  await page.keyboard.press('Control+KeyA')
  await page.waitForTimeout(500)
  await tap(148,883)
  await capture('story-bulk')
  const change=await response('sessions/table/graph-nodes/status','PATCH',53,592)
  assert.deepEqual(change,{level:'chapters',ids:[1,2],status:'ready'})
  assert.ok(!requests.some(r=>r.endsWith('graph-nodes/delete')))
  await page.keyboard.press('Escape')
  await page.mouse.dblclick(168,280,{delay:50})
  await capture('story-scene')
  await page.mouse.dblclick(185,312,{delay:50})
  await capture('story-block')
  assert.ok(requests.includes('GET /sessions/table/scenes/11/block-graph'))
  await page.goto(url+'#/sessions/table?view=journal&occurrence=12')
  await capture('diary-list',1400)
  assert.ok(requests.includes('GET /sessions/table/occurrences'))
  assert.ok(requests.includes('GET /sessions/table/journal'))
  await tap(344,219)
  await capture('diary-add-meeting')
  await tap(118,655)
  await page.keyboard.type('Test path',{delay:40})
  await tap(94,769)
  const created=await response('sessions/table/occurrences','POST',326,883)
  assert.equal(created.number,2)
  assert.equal(created.name,'Test path')
  assert.match(created.date,/^\d{4}-\d{2}-\d{2}$/)
  await capture('diary-meeting')
  assert.ok(page.url().endsWith("view=journal&occurrence=13"))
  await tap(102,463)
  await capture('diary-add-entry')
  await tap(145,556)
  await page.keyboard.type('Harbor',{delay:45})
  const event=await response('journals/journal-a/sections/16/entries','POST',326,883)
  assert.equal(event.type,'event')
  assert.equal(event.title,'Harbor')
  assert.equal(event.expectedGraphRevision,7)
  assert.ok(event.clientActionId)
  await capture('diary-entry')
  await page.setViewportSize({width:1440,height:980})
  await capture('diary-wide')
}

// Signed-in fixture only. Direct navigation also tests the owner guard on a public sheet.
export async function sheetRecordsSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const actor=url+'api/char/hero'
  const pages=[]
  await page.route(actor+'/history**',route=>{
    const before=new URL(route.request().url()).searchParams.get('before')
    pages.push(before)
    const changes=Array.from({length:before?1:50},(_,i)=>({
      id:before?9:300-i*3,version:before?1:51-i,createdAt:'2026-12-27T18:24:00Z',
      patches:[{op:'set',path:['values','hp','current'],value:21}],
      inverse:[{op:'set',path:['values','hp','current'],value:27}],
      metadata:[{events:[{action:'Урон'}]}],
    }))
    changes[1] && Object.assign(changes[1],{patches:[],inverse:[],metadata:[{kind:'metadata',field:'publicVisible',before:false,after:true}]})
    return route.fulfill({json:{changes}})
  })
  async function open(id,tab){
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===url+'api/char/'+id && r.ok())
    await page.goto(url+'#/char/'+id+'?tab='+tab)
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1700)
  }
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(630)}
  await open('hero','history')
  await capture('records-history')
  assert.deepEqual(pages,[null])
  await tap(144,320)
  await capture('records-detail')
  await page.mouse.move(160,620)
  await page.mouse.wheel(0,9000)
  await capture('records-more',1500)
  await tap(193,878)
  await capture('records-older')
  assert.deepEqual(pages,[null,'153'])
  await page.route(url+'api/char/portrait',async route=>{
    const row=await (await route.fetch()).json()
    await route.fulfill({json:{...row,userId:301,publicVisible:true}})
  })
  await open('portrait','history')
  await capture('records-viewer')
  assert.ok(!requests.some(r=>r.includes('/char/portrait/history')))
  assert.ok(!requests.some(r=>r.startsWith('POST /char/portrait/journals')))
  const personal={uuid:'own',kind:'personal',name:'Личный дневник',graph:{revision:7},sections:[
    {id:21,title:'В городе',events:[
      {id:27,type:'battle',title:'У ворот',payload:{combatants:[{id:'p',source:'custom',name:'Страж',count:2,hp:13,ac:15,desc:'Патруль'}]}},
      {id:28,type:'dialog',title:'Пропуск',payload:{dialogue:[
        {id:'a',speaker:'Страж',text:'Кто идёт?',color:'#efb856'},{id:'b',speaker:'Аделина',text:'Путники.'}]}}
    ]},{id:22,title:'Перевал',events:[
      {id:31,type:'quest',title:'Найти ключ',desc:'<p>Путь через пещеру</p>',authorName:'Аделина',
        changedAt:'2026-12-27T12:00:00Z',payload:{other:8,quest:{reward:'150 золотых',objectives:[
          {id:'a',text:'Исследовать вход',done:false},{id:'b',text:'Открыть сундук',done:false}]}}}
    ]}]}
  const campaign={uuid:'shared',kind:'session',sessionUuid:'table',sessionName:'Маяк на скалах',name:'Кампания',
    graph:{revision:3},sections:[{id:17,title:'Утёс',occurrenceId:98,date:'2026-11-24',number:1,events:[
      {id:50,type:'event',title:'Встреча на берегу',desc:'Завтра на рассвете',changedAt:'2026-12-01T10:00:00Z'}]}]}
  let current=campaign,created=false
  const mutations=[]
  const state=()=>({journal:current,sources:created?[campaign,personal]:[campaign],canSelectSource:true,canEdit:current===personal})
  await page.route(actor+'/journal',route=>route.fulfill({json:state()}))
  await page.route(actor+'/journals',route=>{
    assert.equal(route.request().method(),'POST')
    mutations.push('create')
    created=true
    current=personal
    return route.fulfill({status:201,json:state()})
  })
  await page.route(actor+'/journal-source',route=>{
    const next=route.request().postDataJSON().journalUuid
    assert.ok(next==='shared'||next==='own'&&created)
    mutations.push(next)
    current=next==='shared'?campaign:personal
    return route.fulfill({json:state()})
  })
  await page.route(url+'api/journals/own/entries/31',route=>{
    assert.equal(route.request().method(),'PATCH')
    const body=route.request().postDataJSON()
    const previous=personal.sections[1].events[0]
    assert.equal(body.expectedChangedAt,previous.changedAt)
    assert.equal(body.payload.other,8)
    mutations.push('goal')
    Object.assign(previous,body,{changedAt:'2026-12-27T12:30:00Z'})
    return route.fulfill({json:state()})
  })
  await open('hero','journal')
  await capture('records-campaign')
  assert.deepEqual(mutations,[])
  await tap(68,397)
  await capture('records-personal')
  assert.deepEqual(mutations,['create'])
  await tap(86,900)
  assert.deepEqual(mutations,['create','goal'])
  const saved=personal.sections[1].events[0]
  assert.deepEqual(saved.payload.quest.objectives.map(goal=>[goal.id,goal.done]),[['a',true],['b',false]])
  assert.equal(saved.payload.quest.reward,'150 золотых')
  await capture('records-checked')
  await tap(89,502)
  await capture('records-first')
  await tap(154,400)
  await capture('records-return')
  await tap(66,400)
  await capture('records-remembered')
  await page.mouse.move(160,700)
  await page.mouse.wheel(0,800)
  await capture('records-timeline')
  let order
  await page.route(url+'api/journals/own/sections/21/entries/order',route=>{
    assert.equal(route.request().method(),'PUT')
    order=route.request().postDataJSON()
    const section=personal.sections[0]
    section.events=order.entryIds.map(id=>section.events.find(e=>e.id===id))
    return route.fulfill({json:state()})
  })
  await tap(237,493)
  await capture('records-ordering')
  await page.mouse.move(126,650)
  await page.mouse.down()
  await page.waitForTimeout(740)
  await page.mouse.move(145,814,{steps:10})
  await page.mouse.up()
  await page.waitForTimeout(740)
  await capture('records-moved')
  assert.deepEqual(order,{entryIds:[28,27],expectedEntryIds:[27,28]})
  await tap(68,493)
  await tap(171,543)
  await capture('records-filtered')
  assert.deepEqual(mutations,['create','goal','shared','own'])
  await open('hero','personality')
  await capture('records-personality')
  await tap(96,275)
  await capture('records-edit')
  const writes=()=>requests.filter(r=>r==='PATCH /char/hero/data').length
  assert.equal(writes(),0)
  await tap(96,809)
  await page.keyboard.insertText('Не сохранять')
  await tap(239,882)
  assert.equal(writes(),0)
  await tap(94,276)
  await tap(95,810)
  await page.keyboard.insertText('Моряк')
  for(const width of [834,1440,390]){
    await page.setViewportSize({width,height:915})
    await capture('records-edit-'+width,1300)
  }
  const done=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:10000})
  await tap(318,886)
  const result=await done
  assert.ok(result.ok())
  const [field]=result.request().postDataJSON().patches
  assert.deepEqual(field.path,['values','person_origin'])
  assert.equal(field.value,'Моряк')
  await open('hero','personality')
  assert.equal((await (await page.request.get(actor)).json()).data.values.person_origin,'Моряк')
  assert.equal(writes(),1)
  await capture('records-saved')
  // A personal journal is created only on an explicit visit to the empty diary.
  let attempts=0
  await page.route(actor+'/journal',route=>route.fulfill({json:attempts?state():{journal:null,canSelectSource:true}}))
  await page.route(actor+'/journals',route=>{
    attempts++
    return route.fulfill({status:201,json:state()})
  })
  await open('hero','personality')
  assert.equal(attempts,0)
  await open('hero','journal')
  assert.equal(attempts,1)
  await open('hero','journal')
  assert.equal(attempts,1)
}

export async function questSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const book={uuid:'own',kind:'personal',name:'Личный дневник',graph:{revision:7},
    sections:[{id:21,title:'В городе',events:[]}]}
  const doc=()=>({journal:book,sources:[book],canSelectSource:true,canEdit:true})
  const posts=[]
  await page.route(url+'api/char/hero/journal',route=>route.fulfill({json:doc()}))
  await page.route(url+'api/journals/own/sections/21/entries',route=>{
    assert.equal(route.request().method(),'POST')
    const entry=route.request().postDataJSON()
    posts.push(entry)
    book.sections[0].events.push({...entry,id:51,changedAt:'2026-12-27T18:22:00Z'})
    book.graph.revision++
    return route.fulfill({status:201,json:doc()})
  })
  await page.setViewportSize({width:390,height:915})
  const ready=page.waitForResponse(r=>r.url()===url+'api/char/hero/journal' && r.ok())
  await page.goto(url+'#/char/hero?tab=journal')
  await ready
  await page.waitForTimeout(1400)
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  await capture('quest-empty')
  await tap(96,594)
  await capture('quest-create')
  await tap(80,556)
  await page.keyboard.insertText('Ключ от башни')
  await tap(311,486)
  await capture('quest-types')
  await tap(95,728)
  await capture('quest-fields')
  await tap(95,815)
  await page.keyboard.insertText('Карта')
  await tap(90,742)
  await tap(326,882)
  assert.equal(posts.length,0)
  await capture('quest-blank-goal')
  await tap(144,689)
  await page.keyboard.insertText('Найти тайник')
  await tap(326,882)
  await capture('quest-created')
  assert.equal(posts.length,1)
  const [entry]=posts
  assert.ok(entry.clientActionId)
  assert.equal(entry.expectedGraphRevision,7)
  assert.equal(entry.type,'quest')
  assert.equal(entry.title,'Ключ от башни')
  assert.equal(entry.payload.quest.reward,'Карта')
  const [goal]=entry.payload.quest.objectives
  assert.ok(goal.id)
  assert.equal(goal.text,'Найти тайник')
  assert.equal(goal.done,false)
  assert.ok(!requests.some(r=>r.startsWith('PATCH /char/hero/data')))
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('quest-reopened',2400)
  assert.equal(posts.length,1)
}

export async function journalConflictSmoke(page,url,capture){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const api=url+'api/',book=api+'journals/own',source=api+'char/hero/journal'
  const row={id:28,type:'event',title:'Пропуск',desc:'Путники',changedAt:'2026-12-27T18:22:00Z'}
  const events=[{...row,id:27,title:'У ворот'},row]
  const journal={uuid:'own',kind:'personal',name:'Личный дневник',graph:{revision:7},
    sections:[{id:21,title:'В городе',events}]}
  const actions=[]
  await page.route(source,route=>{
    actions.push('source')
    return route.fulfill({json:{journal,sources:[journal],canEdit:true,canSelectSource:true}})
  })
  await page.route(book,route=>{
    actions.push('compare')
    return route.fulfill({json:{journal,canEdit:true}})
  })
  await page.route(book+'/entries/28',route=>{
    const change=route.request().postDataJSON()
    assert.equal(route.request().method(),'PATCH')
    assert.equal(change.expectedChangedAt,row.changedAt)
    assert.equal(change.title,'Моя запись')
    actions.push('patch')
    row.title='На сервере'
    row.changedAt='2026-12-27T18:23:00Z'
    return route.fulfill({status:409,json:{error:'Запись изменена'}})
  })
  await page.route(book+'/sections/21/entries/order',route=>{
    assert.deepEqual(route.request().postDataJSON(),{entryIds:[28,27],expectedEntryIds:[27,28]})
    actions.push('move')
    events.reverse()
    return route.fulfill({status:409,json:{error:'Порядок изменился'}})
  })
  const ready=page.waitForResponse(r=>r.url()===source && r.ok())
  await page.goto(url+'#/char/hero?tab=journal')
  await ready
  await page.waitForTimeout(1400)
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  await capture('journal-source')
  await tap(240,646)
  await capture('journal-form')
  await tap(90,557)
  await page.keyboard.press('Control+KeyA')
  await page.keyboard.insertText('Моя запись')
  await tap(320,884)
  await capture('journal-compare')
  assert.deepEqual(actions,['source','patch','compare'])
  await tap(290,884)
  await capture('journal-draft')
  await tap(228,884)
  await capture('journal-updated')
  await tap(236,588)
  await capture('journal-reorder')
  await tap(336,689)
  await capture('journal-reloaded')
  assert.deepEqual(actions,['source','patch','compare','source','move','source'])
}

// Compare only the reading area. The sheet chrome contains intentionally animated controls.
export async function longJournalSmoke(page,url,capture){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const master=process.argv.includes('--meeting')
  const label=master?'meeting-long-':'journal-long-'
  await page.setViewportSize({width:master?1440:390,height:915})
  const source=url+(master?'api/sessions/table/journal':'api/char/hero/journal')
  const events=Array.from({length:1000},(_,i)=>({
    id:i+1,type:'event',title:'Переход №'+(i+1),changedAt:'2026-12-27T18:22:00Z',
    desc:'<p>Запись об экспедиции <b>у перевала</b>. '+('Обоз прибыл к ночи. '.repeat(1+i%5))+'</p>',
  }))
  const journal={uuid:'own',kind:'personal',name:'Путевой дневник',graph:{revision:7},
    sections:[{id:21,title:'В горах',events}]}
  if(master){
    const fixture=await (await page.request.get(source)).json()
    Object.assign(journal,fixture.journal)
    journal.sections[0].events=events
  }
  let reads=0
  await page.route(source,route=>{
    assert.equal(route.request().method(),'GET')
    reads++
    if(reads===2){
      const size=process.argv.includes('--many-entries')?130:1
      for(let i=1;i<=size;i++)events.push({...events[0],id:1000+i,title:'Новая запись спутника №'+i})
    }
    return route.fulfill({json:{journal,sources:[],canEdit:true,canSelectSource:!master,canManage:master}})
  })
  const ready=page.waitForResponse(r=>r.url()===source && r.ok())
  await page.goto(url+(master?'#/sessions/table?view=journal&occurrence=12':'#/char/hero?tab=journal'))
  await ready
  await page.waitForTimeout(1700)
  const region=()=>page.screenshot({clip:master?{x:700,y:260,width:480,height:550}:{x:25,y:242,width:334,height:628}})
  await capture(label+'first')
  await page.mouse.move(0,0)
  await page.waitForTimeout(300)
  const opening=await region()
  await page.mouse.move(master?810:160,610)
  await page.mouse.wheel(0,4800)
  await page.waitForTimeout(1300)
  await capture(label+'reading')
  const before=await region()
  assert.ok(!before.equals(opening),'Scroll did not move the feed')
  assert.equal(reads,1)
  await page.waitForResponse(r=>r.url()===source && r.ok(),{timeout:17000})
  await page.waitForTimeout(1500)
  await capture(label+'refresh')
  assert.ok(before.equals(await region()),'A new entry displaced the current reading position')
  await page.mouse.wheel(0,-12000)
  await page.mouse.move(0,0)
  await page.waitForTimeout(1300)
  await capture(label+'new')
  assert.ok(!opening.equals(await region()),'New entry did not appear at the top')
  assert.equal(reads,2)
}
