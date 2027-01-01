import assert from 'node:assert/strict'

export async function encounterStatusesSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/sessions/table/encounter'
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const patch=async(x,y)=>{
    const task=page.waitForResponse(r=>r.url()===endpoint&&r.request().method()==='PATCH',{timeout:8500})
    await tap(x,y)
    const result=await task
    assert.ok(result.ok())
    const packet=result.request().postDataJSON()
    const rows=packet.patches.find(row=>row.path[0]==='combatants')?.value
    return rows?.find(row=>row.uid==='npc-1')??packet
  }
  await page.setViewportSize({width:390,height:915})
  const read=page.waitForResponse(r=>r.url()===endpoint&&r.ok())
  await page.goto(url+'#/sessions/table?view=combat')
  await read
  await capture('status-stage',1700)
  await tap(213,541)
  await capture('status-edit')
  await tap(343,626)
  await tap(66,756)
  await page.keyboard.press('Control+KeyA')
  await page.waitForTimeout(140)
  await page.keyboard.insertText('7')
  await page.waitForTimeout(370)
  const updated=await patch(323,881)
  assert.equal(updated.effectInstances[0].params.level,3)
  assert.equal(updated.effectInstances[0].duration.value,7)
  assert.equal(updated.effectInstances[0].concentration,true)
  assert.equal(updated.effectInstances[0].source.label,'Аделина')
  assert.equal(updated.effectInstances[1].params.level,1)
  assert.deepEqual(updated.states,[191])
  await capture('status-changed')
  const advanced=await patch(166,275)
  assert.equal(advanced.patches.find(p=>p.path[0]==='round').value,3)
  assert.ok(!advanced.patches.some(p=>p.path[0]==='combatants'))
  await tap(157,534)
  await capture('status-condition')
  const unmarked=await patch(217,607)
  assert.deepEqual(unmarked.states,[])
  assert.deepEqual(unmarked.effectInstances,updated.effectInstances)
  await capture('status-unmarked')
  await tap(144,540)
  await tap(79,813)
  await capture('status-remove')
  const single=await patch(318,881)
  assert.deepEqual(single.effectInstances,[updated.effectInstances[1]])
  await tap(128,452)
  await capture('status-npc-menu')
  await tap(110,674)
  await capture('status-picker',1350)
  await tap(96,804)
  const restored=await patch(311,885)
  assert.deepEqual(restored.states,[191])
  assert.deepEqual(restored.effectInstances,single.effectInstances)
  for(const [name,width,height] of [['fold',710,845],['desktop',1440,940]]) {
    await page.setViewportSize({width,height})
    await capture('status-'+name)
  }
  await page.goto('about:blank')
  const persisted=page.waitForResponse(r=>r.url()===endpoint&&r.ok())
  await page.goto(url+'#/sessions/table?view=combat')
  const snapshot=(await (await persisted).json()).data
  assert.equal(snapshot.round,3)
  assert.deepEqual(snapshot.combatants.find(row=>row.uid==='npc-1'),restored)
  assert.equal(requests.filter(r=>r==='PATCH /sessions/table/encounter').length,5)
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  await page.goto(url+'#/char/hero?tab=states')
  await page.waitForSelector('canvas')
  await capture('status-sheet',1900)
  await tap(105,837)
  await capture('status-sheet-editor')
  await tap(345,626)
  const save=page.waitForResponse(r=>r.url()===url+'api/char/hero/data'&&r.request().method()==='PATCH',{timeout:6500})
  await tap(318,881)
  const result=await save
  assert.ok(result.ok())
  const operation=result.request().postDataJSON().patches[0]
  assert.equal(operation.path[2].id,'party-cover')
  assert.equal(operation.value.params.level,3)
  assert.equal(operation.value.duration.value,3)
  await capture('status-sheet-confirmed')
}
