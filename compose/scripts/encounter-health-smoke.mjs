import assert from 'node:assert/strict'

export async function encounterHealthSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/sessions/table/encounter'
  const route=url+'#/sessions/table?view=combat'
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(600)}
  await page.setViewportSize({width:390,height:915})
  const loaded=page.waitForResponse(r=>r.url()===endpoint&&r.ok(),{timeout:10000})
  await page.goto(route)
  await loaded
  await capture('battle-health',1500)
  await tap(188,492)
  await capture('battle-calculator')
  async function commit(x,y) {
    const damage=x===78
    const saved=page.waitForResponse(r=>damage?r.url()===url+'api/sessions/table/impacts':
      r.url()===endpoint&&r.request().method()==='PATCH',{timeout:6500})
    await tap(x,y)
    const result=await saved
    assert.ok(result.ok())
    const packet=result.request().postDataJSON()
    if(damage){
      assert.deepEqual(packet.targets,[{target:{kind:'npc',npcUid:'npc-1',encounterId:72}}])
      const hp=(await result.json()).event.data.impacts[0].after
      await page.waitForTimeout(380)
      return {hpCurrent:hp.current,hpTemp:hp.temp}
    }
    const rows=packet.patches.find(p=>p.path[0]==='combatants').value
    assert.equal(rows.find(r=>r.uid==='npc-2').hpCurrent,10)
    await page.waitForTimeout(380)
    return rows.find(r=>r.uid==='npc-1')
  }
  await tap(144,531)
  let guard=await commit(78,753)
  assert.equal(guard.hpTemp,0)
  assert.equal(guard.hpCurrent,6)
  await capture('battle-wounded')
  await tap(142,534)
  guard=await commit(191,754)
  assert.equal(guard.hpCurrent,12)
  await tap(239,636)
  guard=await commit(309,753)
  assert.equal(guard.hpTemp,3)
  await tap(58,636)
  await tap(144,585)
  guard=await commit(78,753)
  assert.equal(guard.hpCurrent,0)
  assert.equal(guard.hpTemp,0)
  await capture('battle-down')
  guard=await commit(215,411)
  assert.equal(guard.position,'dead')
  assert.equal(guard.defeatedOnScene,true)
  await capture('battle-defeated')
  await tap(188,492)
  await capture('battle-revive')
  await tap(109,815)
  await page.keyboard.press('Control+KeyA')
  await page.waitForTimeout(200)
  await page.keyboard.insertText('5')
  await capture('battle-selected-hp')
  guard=await commit(322,881)
  assert.equal(guard.hpCurrent,5)
  assert.equal(guard.position,'combat')
  assert.equal(guard.initiative,11)
  assert.equal(guard.reserveTabId,'wolves')
  assert.equal(guard.defeatedOnScene,undefined)
  assert.equal(guard.hpDsSuccess,0)
  assert.equal(guard.hpDsFailure,0)
  // Finish the old page's polling before waiting for the new document.
  await page.goto('about:blank')
  const reload=page.waitForResponse(r=>r.url()===endpoint&&r.request().method()==='GET'&&r.ok(),{timeout:10000})
  await page.goto(route)
  const restored=await (await reload).json()
  assert.equal(restored.data.round,2)
  assert.equal(restored.data.turnIndex,1)
  assert.equal(restored.data.combatants.find(row=>row.uid==='npc-1').hpCurrent,5)
  await capture('battle-restored',1200)
  for(const [kind,width,height] of [['fold',710,845],['desktop',1440,940]]) {
    await page.setViewportSize({width,height})
    await capture('battle-'+kind,1100)
  }
  await page.setViewportSize({width:390,height:915})
  await page.waitForTimeout(800)
  await tap(143,337)
  await capture('battle-reserve')
  const sheet=page.waitForResponse(r=>r.url()===url+'api/char/hero'&&r.ok(),{timeout:8000})
  await tap(148,835)
  await sheet
  await capture('battle-player-hp',1700)
  assert.ok(page.url().includes('tab=health')&&page.url().includes('session=table'))
  await tap(147,537)
  const personal=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===url+'api/char/hero/data',{timeout:8000})
  await tap(70,753)
  const result=await personal
  assert.ok(result.ok())
  const event=result.request().postDataJSON().metadata[0].events[0]
  assert.equal(event.sessionUuid,'table')
  assert.equal(event.data.after.current,15)
  assert.equal(requests.filter(r=>r==='PATCH /sessions/table/encounter').length,4)
  assert.equal(requests.filter(r=>r==='POST /sessions/table/impacts').length,2)
  assert.ok(!requests.includes('GET /char/hero/sessions'))
}
