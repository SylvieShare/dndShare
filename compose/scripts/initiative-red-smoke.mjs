import assert from 'node:assert/strict'

export async function redInitiativeSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:70});await page.waitForTimeout(730)}
  await page.setViewportSize({width:390,height:915})
  const events=[]
  await page.route(root+'/events',async route=>{
    if(route.request().method()!=='POST')return route.continue()
    events.push(route.request().postDataJSON())
    const response=await route.fetch()
    assert.ok(response.ok())
    if(events.length===2)return route.abort()
    return route.fulfill({response})
  })
  const read=page.waitForResponse(r=>r.url()===root+'/encounter'&&r.ok())
  await page.goto(url+'#/sessions/table?view=combat')
  await read
  await page.waitForTimeout(1400)
  await tap(313,694) // first RED session tour
  await tap(182,211)
  await tap(62,211)
  await capture('initiative-red-lost',1700)
  assert.equal(events.length,2)
  const state=(await (await page.request.get(root+'/encounter')).json()).data
  for(const entry of events) {
    const isPlayer=entry.actorCharUuid==='skye'
    assert.equal(entry.data.system,'cyberpunk-red')
    assert.equal(entry.data.sheetInitiative,undefined)
    assert.equal(entry.data.result.parts.at(-1).value,isPlayer?10:6)
    const row=state.combatants.find(r=>isPlayer?r.charUuid==='skye':r.uid==='npc-1')
    assert.equal(entry.data.result.total,row.initiative)
    assert.equal(entry.data.result.parts[0].sides,10)
  }
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('initiative-red-resume',1650)
  const count=()=>requests.filter(v=>v==='PATCH /sessions/table/encounter').length
  assert.equal(count(),2)
  await tap(97,250)
  await capture('initiative-red-restored',1100)
  assert.equal(events.length,3)
  assert.deepEqual(events[1],events[2])
  assert.notEqual(events[0].clientActionId,events[1].clientActionId)
  assert.equal(count(),2)
  assert.deepEqual((await (await page.request.get(root+'/encounter')).json()).data,state)
  const timeline=await (await page.request.get(root+'/events')).json()
  assert.equal(timeline.events.filter(e=>e.data?.kind==='initiative').length,2)
}
