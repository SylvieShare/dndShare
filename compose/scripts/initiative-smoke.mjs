import assert from 'node:assert/strict'

export async function initiativeSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:65});await page.waitForTimeout(620)}
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/hero?session=table')
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2000)
  await tap(158,112)
  await capture('initiative-sheet')
  await tap(153,805)
  await capture('initiative-offer')
  const posted=page.waitForResponse(r=>r.url()===url+'api/char/hero/dice-roll'&&r.ok(),{timeout:8000})
  await tap(290,360)
  const sheet=await posted
  const body=sheet.request().postDataJSON()
  assert.equal(body.prepared.request.kind,'initiative')
  assert.equal(body.prepared.request.eventData.sheetInitiative,true)
  assert.equal(body.prepared.flat,5)
  const events=[]
  page.on('request',req=>{
    if(req.url()===root+'/events'&&req.method()==='POST')events.push(req.postDataJSON())
  })
  const read=page.waitForResponse(r=>r.url()===root+'/encounter'&&r.ok())
  await page.goto(url+'#/sessions/table?view=combat')
  const board=(await (await read).json()).data
  assert.equal(board.combatants.find(r=>r.charUuid==='hero').initiative,19)
  await capture('initiative-prepared',1600)
  await tap(182,211)
  await capture('initiative-staged')
  await tap(62,211)
  await capture('initiative-started',1300)
  assert.equal(events.length,1)
  assert.equal(events[0].data.kind,'initiative')
  assert.equal(events[0].data.npcActor.uid,'npc-1')
  assert.equal(events[0].data.sheetInitiative,undefined)
  const active=(await (await page.request.get(root+'/encounter')).json()).data
  assert.equal(active.active,true)
  assert.equal(active.combatants.find(r=>r.charUuid==='hero').initiative,19)
  const npc=active.combatants.find(r=>r.uid==='npc-1')
  assert.equal(npc.initiative,events[0].data.result.total)
  assert.equal(npc.initiative,events[0].data.result.parts[0].rolls[0]+2)
}
