import assert from 'node:assert/strict'

// The calendar uses civil dates. Audit instants are localized separately by the runtime.
export async function scheduleSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(540)}
  const sample=await (await page.request.get(root+'/journal')).json()
  const journal=sample.journal
  const days=['2020-02-29','2020-03-01','2099-12-30','2099-12-31',null]
  const occurrences=days.map((date,i)=>({id:40+i,number:i+1,date,
    name:['В порту','На перевале','Под сводами','Последний переход','Без даты'][i],
    sectionId:60+i,changedAt:'2026-03-03T22:15:00Z',entryCount:1}))
  journal.sections=occurrences.map(row=>({id:row.sectionId,number:row.number,title:row.name,occurrenceId:row.id,
    date:row.date||'',events:[{id:100+row.id,type:'event',title:'Заметка '+row.number,desc:'На площади зажглись фонари.',
      createdAt:'2026-03-03T22:15:00Z',changedAt:'2026-03-04T10:36:51Z',authorName:'Мирра',changedByName:'Илья',
      sourceSnapshot:{scene:{name:'Мост'},block:{title:'Первый вечер'}}}]}))
  const reads=[],writes=[]
  let editable=false
  await page.route(root+'/occurrences',route=>{
    if(route.request().method()==='POST'){
      const input=route.request().postDataJSON()
      writes.push(input)
      const row={...input,id:61,sectionId:90,entryCount:0,changedAt:'2026-03-04T20:33:00Z'}
      occurrences.push(row)
      journal.sections.push({id:90,occurrenceId:61,title:row.name,number:row.number,date:row.date,events:[]})
      return route.abort()
    }
    assert.equal(route.request().method(),'GET')
    reads.push('meetings')
    return route.fulfill({json:{occurrences}})
  })
  await page.route(root+'/journal',route=>route.fulfill({json:{...sample,journal}}))
  await page.route(url+'api/journals/journal-a/settings',route=>{
    editable=route.request().postDataJSON().playersCanEdit
    journal.playersCanEdit=editable
    return route.fulfill({json:{...sample,journal}})
  })
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url+'#/sessions/table?view=schedule&occurrence=42')
  await page.waitForSelector('canvas')
  await capture('meeting-groups',1900)
  assert.ok(page.url().includes('occurrence=42'))
  assert.ok(reads.length>0)
  await tap(96,221)
  await capture('meeting-first')
  assert.ok(page.url().endsWith('view=journal&occurrence=40'))
  await tap(235,122)
  await capture('meeting-new-form')
  await tap(897,515)
  await capture('meeting-calendar',1450)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(630)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(1000)
  await tap(1341,137)
  await capture('meeting-permission')
  await tap(1284,220)
  assert.equal(editable,true)
  await tap(1340,289)
  await capture('meeting-audit')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  await tap(237,122)
  await tap(659,456)
  await page.keyboard.insertText('Ветер с моря')
  await page.waitForTimeout(360)
  await tap(911,662)
  assert.equal(writes.length,0,'A meeting with no selected date was accepted')
  await tap(565,572)
  await tap(913,638)
  await capture('meeting-recovered',1600)
  assert.equal(writes.length,1)
  assert.equal(writes[0].name,'Ветер с моря')
  assert.equal(writes[0].number,6)
  assert.ok(page.url().endsWith('view=journal&occurrence=61'))
  await page.goto(url+'#/sessions/table?view=journal')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('meeting-remembered',1800)
  assert.equal(writes.length,1)
  const endpoint=url+'api/char/hero/journal'
  const rights=[]
  await page.route(endpoint,route=>{
    rights.push(editable)
    const source={...journal,sections:[journal.sections[0]]}
    return route.fulfill({json:{journal:source,canEdit:editable,canSelectSource:true,sources:[source]}})
  })
  const loaded=page.waitForResponse(r=>r.url()===endpoint&&r.ok(),{timeout:10000})
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/hero?tab=journal')
  await loaded
  await capture('meeting-writer',1300)
  async function visibility(state){
    await page.evaluate(value=>{
      Object.defineProperty(document,'visibilityState',{configurable:true,value})
      document.dispatchEvent(new Event('visibilitychange'))
    },state)
    await page.waitForTimeout(350)
  }
  await tap(91,550)
  await capture('meeting-writing')
  await visibility('hidden')
  editable=false
  await visibility('visible')
  await capture('meeting-still-writing')
  assert.deepEqual(rights,[true],'Refreshing replaced a draft')
  const refreshed=page.waitForResponse(r=>r.url()===endpoint&&r.ok(),{timeout:6000})
  await page.keyboard.press('Escape')
  await refreshed
  await capture('meeting-read-only',1000)
  assert.deepEqual(rights,[true,false])
  await visibility('hidden')
  editable=true
  const allowed=page.waitForResponse(r=>r.url()===endpoint&&r.ok(),{timeout:6000})
  await visibility('visible')
  await allowed
  await capture('meeting-restored')
  assert.deepEqual(rights,[true,false,true])
  assert.ok(!requests.some(r=>r==='POST /char/hero/journals'))
  assert.ok(!requests.some(r=>r.startsWith('PATCH /char/hero/data')))
}
