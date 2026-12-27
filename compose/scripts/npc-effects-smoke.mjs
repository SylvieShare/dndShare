import assert from 'node:assert/strict'

export async function npcEffectsSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const read=async()=> (await (await page.request.get(root+'/encounter')).json()).data.combatants[0]
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table?view=combat')
  await page.waitForSelector('canvas')
  await capture('npc-effects-stage',1800)
  const before=await read()
  await tap(213,541)
  await capture('npc-effects-action')
  const events=[],d20=[]
  await page.route(root+'/d20',route=>{
    d20.push(route.request().postDataJSON())
    return route.fulfill({json:{rolls:[14],karmic:true,balanceBefore:0,balanceAfter:-0.4}})
  })
  await page.route(root+'/events',async route=>{
    if(route.request().method()!=='POST')return route.continue()
    events.push(route.request().postDataJSON())
    const response=await route.fetch()
    assert.ok(response.ok())
    if(events.length===1)return route.abort()
    return route.fulfill({response})
  })
  const roll=async(lost=false)=>{
    const posted=page.waitForResponse(r=>r.url()===root+'/events'&&r.request().method()==='POST',{timeout:20000})
    await tap(116,624)
    if(lost){
      await capture('npc-effects-lost',650)
      assert.equal(events.length,1)
      const committed=await read()
      await page.reload()
      await page.waitForSelector('canvas')
      await capture('npc-effects-resume',1600)
      await tap(97,250)
      assert.deepEqual(await read(),committed)
      assert.deepEqual(events[0],events[1])
    }
    const result=await posted
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    assert.equal(body.data.npcActor.uid,'npc-1')
    assert.equal(body.data.source.itemId,190)
    assert.equal(body.data.damageRoll,undefined)
    return body.data
  }
  const damage=await roll(true)
  const hit=await read()
  assert.equal(damage.kind,'dice')
  assert.equal(hit.hpTemp,0)
  assert.equal(hit.hpCurrent,14-damage.result.total)
  assert.equal(hit.effectInstances[0].params.damage_phase,'initial_save')
  assert.deepEqual(hit.effectInstances[1],before.effectInstances[1])
  await capture('npc-effects-hit',700)
  await tap(213,541)
  await capture('npc-effects-save')
  const save=await roll()
  assert.equal(d20.length,1)
  assert.equal(d20[0].npcUid,'npc-1')
  assert.equal(d20[0].requestId,events[2].clientActionId)
  assert.equal(save.source.instanceUid,'first')
  assert.equal(save.result.total,19)
  assert.equal(save.kind,'saving_throw')
  assert.equal(save.result.total,save.result.parts[0].rolls[0]+5)
  const ended=await read()
  assert.deepEqual(ended.effectInstances,[before.effectInstances[1]])
  assert.deepEqual(ended.states,before.states)
  assert.equal(ended.hpCurrent,hit.hpCurrent)
  assert.equal(requests.filter(r=>r==='PATCH /sessions/table/encounter').length,2)
  const log=await (await page.request.get(root+'/events')).json()
  assert.equal(log.events.length,2)
  assert.equal(events.length,3)
  await capture('npc-effects-ended',750)
}
