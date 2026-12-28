import assert from 'node:assert/strict'

export async function inventoryEventsSmoke(page,url,capture,requests,historyEvents){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/hero'
  await page.setViewportSize({width:390,height:915})
  const ready=page.waitForResponse(r=>r.url()===endpoint+'/sessions' && r.ok())
  await page.goto(url+'#/char/hero?tab=inventory&session=table')
  await ready
  await page.waitForTimeout(1400)
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(570)}
  await capture('bag-before')
  await tap(58,397)
  await capture('bag-menu')
  const writes=()=>requests.filter(r=>r==='PATCH /char/hero/data').length
  async function change(x,y,type) {
    const saved=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint+'/data',{timeout:7500})
    await tap(x,y)
    const result=await saved
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    assert.ok(body.patches.length)
    const events=body.metadata.flatMap(m=>m.events)
    assert.equal(events.length,1)
    const [event]=events
    assert.equal(event.type,type)
    assert.equal(event.sessionUuid,'table')
    assert.ok(event.clientActionId)
    assert.equal(historyEvents.at(-1)?.clientActionId,event.clientActionId)
    if(type==='item_added'){
      const replay=await page.request.patch(endpoint+'/data',{data:result.request().postData(),headers:{'Content-Type':'application/json'}})
      assert.ok(replay.ok())
      assert.equal(historyEvents.length,1)
    }
    await page.waitForTimeout(650)
    return event.data
  }
  assert.equal(writes(),0)
  const added=await change(335,594,'item_added')
  assert.deepEqual([added.source.name,added.count,added.remaining],['Факел',1,4])
  await capture('bag-plus')
  const reduced=await change(266,594,'item_removed')
  assert.deepEqual([reduced.source.instanceUid,reduced.count,reduced.remaining],['torch',1,3])
  await tap(144,691)
  await capture('bag-confirm')
  await tap(169,518)
  assert.equal(writes(),3)
  await capture('bag-cancel')
  await tap(144,691)
  const deleted=await change(278,520,'item_removed')
  assert.deepEqual([deleted.source.name,deleted.count,deleted.remaining],['Факел',3,0])
  await tap(350,298)
  await capture('bag-edit')
  await tap(95,813)
  await capture('bag-confirm-section')
  assert.equal(writes(),4)
  const section=await change(327,882,'item_removed')
  assert.equal(section.sectionName,'Сумка')
  assert.deepEqual(section.removedEntries.map(e=>[e.source.name,e.count,e.remaining]),[['Верёвка',2,0]])
  assert.equal(historyEvents.length,4)
  assert.equal(new Set(historyEvents.map(e=>e.clientActionId)).size,4)
  const model=(await (await page.request.get(endpoint)).json()).data.values.items
  assert.equal(model.sections.length,1)
  assert.equal(model.sections[0].items.length,0)
  assert.notEqual(model.sections[0].id,'bag')
  await capture('bag-after')
  historyEvents.push({id:904,sessionUuid:'table',type:'money_transfer',action:'Передача денег',
    actorName:'Аделина',createdAt:'2026-12-27T10:00:04Z',visibility:'public',authorUserId:7,sessionOwnerUserId:7,
    data:{senderName:'Аделина',recipientName:'Мирра',currencyId:72,currencyName:'Кроны',amount:4000000001}})
  const live=page.waitForResponse(r=>r.url().split('?')[0]===url+'api/sessions/table/live'&&r.ok(),{timeout:15000})
  await page.goto(url+'#/sessions/table?view=events')
  await page.reload()
  await live
  await capture('bag-chronicle',1900)
  assert.equal(writes(),5)
}
