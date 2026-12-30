import assert from 'node:assert/strict'

// Dedicated local sheet so the creation, level-up and printing scenarios stay independent.
export async function abilitiesSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url+'#/char/apprentice?tab=abilities')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(3500)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:55})
    await page.waitForTimeout(440)
  }
  async function commit(x,y) {
    const done=page.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===url+'api/char/apprentice/data',{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    await page.waitForTimeout(550)
    return result.request().postDataJSON().patches
  }
  const start=requests.length
  await tap(550,288)
  await capture('ability-options',1200)
  await tap(937,566)
  await capture('ability-selected')
  const selected=await commit(915,562)
  const abilities=selected.find(change=>change.path.join('.')==='values.abilities_class').value
  assert.deepEqual(abilities.map(a=>a.id),[131,132])
  assert.equal(abilities[1].selection_source,131)
  assert.ok(abilities[1].uid)
  const spells=selected.find(change=>change.path.join('.')==='values.spells').value
  assert.equal(spells.grants[0].id,96)
  assert.equal(spells.grants[0].source.item_id,132)
  assert.equal(spells.tabs[0].key,'bard')
  await tap(765,105)
  await tap(488,304)
  await tap(725,545)
  await capture('expiry-confirm')
  const writes=()=>requests.slice(start).filter(r=>r.startsWith('PATCH '))
  assert.equal(writes().length,1)
  await tap(573,666)
  assert.equal(writes().length,1)
  await tap(725,545)
  const expiry=await commit(609,615)
  assert.equal(expiry[0].op,'remove')
  assert.equal(expiry[0].path.at(-1).id,'chalk')
  assert.deepEqual(expiry.find(change=>change.path.at(-1)==='slots').value,{rope:1})
  assert.equal(writes().length,2)
  await capture('expiry-removed')
}

export async function resourceSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/hero'
  await page.setViewportSize({width:390,height:915})
  const memberships=page.waitForResponse(r=>r.url()===endpoint+'/sessions'&&r.ok())
  await page.goto(url+'#/char/hero?tab=abilities&session=table')
  await memberships
  await page.waitForTimeout(1400)
  async function tap(x,y){await page.mouse.click(x,y,{delay:45});await page.waitForTimeout(550)}
  const writes=()=>requests.filter(r=>r==='PATCH /char/hero/data').length
  async function commit(x,y){
    const done=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint+'/data',{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    await page.waitForTimeout(700)
    const body=result.request().postDataJSON()
    assert.ok(body.patches.length)
    const events=body.metadata[0].events
    assert(events.every(e=>e.sessionUuid==='table'&&e.clientActionId))
    return events
  }
  await capture('resource-before')
  assert.equal(writes(),0)
  const [recover]=await commit(119,308)
  assert.equal(recover.type,'resource_used')
  assert.equal(recover.data.remaining,3)
  assert.equal(recover.data.resourceChanges[0].delta,2)
  const [use]=await commit(82,308)
  assert.equal(use.type,'resource_used')
  assert.equal(use.action,'Расход ресурса')
  assert.equal(use.data.remaining,1)
  assert.equal(use.data.resourceChanges[0].delta,-2)
  assert.notEqual(use.clientActionId,recover.clientActionId)
  await tap(359,35)
  await tap(165,227)
  await capture('rest-menu')
  await tap(193,109)
  await capture('rest-confirm')
  await tap(139,674)
  assert.equal(writes(),2)
  await tap(193,109)
  await tap(194,335)
  await capture('rest-batch')
  await tap(302,503)
  const events=await commit(279,684)
  assert.deepEqual(events.map(e=>e.type),['spell_slot_changed','rest_completed'])
  const [slot,rest]=events
  assert.equal(slot.data.slotPool,'short_rest')
  assert.equal(slot.data.resourceChanges[0].delta,1)
  assert.notEqual(slot.clientActionId,rest.clientActionId)
  assert.equal(rest.data.kind,'short')
  assert.deepEqual(rest.data.hitDiceSpent,[{die:'d8',count:1}])
  assert.deepEqual(rest.data.resourcesRecovered,['Печати'])
  const values=(await (await page.request.get(endpoint)).json()).data.values
  assert.equal(values.hp.current-4,rest.data.hpRecovered)
  assert.equal(values.hp.hitDice[0].used,2)
  assert.equal(values.spells.slot_pools.short_rest[0].used,0)
  assert.equal(values.spells.slot_pools.long_rest[0].used,1)
  assert.equal(values.resources[0].value,4)
  assert.equal(writes(),3)
  await capture('rest-complete')
  const history=await (await page.request.get(url+'api/sessions/table/events')).json()
  assert.deepEqual(history.events.map(e=>e.clientActionId),[recover,use,...events].map(e=>e.clientActionId))
  const loaded=page.waitForResponse(r=>r.url().split('?')[0]===url+'api/sessions/table/live' && r.ok(),{timeout:15000})
  await page.goto(url+'#/sessions/table?view=events')
  await page.reload()
  await loaded
  await capture('resource-chronicle',1900)
  for(const width of [834,1440]){
    await page.setViewportSize({width,height:915})
    await capture('resource-chronicle-'+width)
  }
  assert.equal(writes(),3)
  // An inaccessible deep link must never publish to the first available table.
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===endpoint+'/sessions'&&r.ok())
  await page.goto(url+'#/char/hero?tab=abilities&session=missing')
  await ready
  await page.waitForTimeout(1400)
  const isolated=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint+'/data',{timeout:8500})
  await tap(82,308)
  const patch=(await isolated).request().postDataJSON()
  assert.ok(patch.patches.length)
  assert.deepEqual(patch.metadata??[],[])
  assert.equal(writes(),4)
}

export async function dawnSmoke(page,url,capture,requests,historyEvents){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/hero'
  await page.setViewportSize({width:390,height:915})
  const ready=page.waitForResponse(r=>r.url()===endpoint+'/sessions'&&r.ok())
  await page.goto(url+'#/char/hero?tab=inventory&session=table')
  await ready
  await page.waitForTimeout(1400)
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(650)}
  const writes=()=>requests.filter(r=>r==='PATCH /char/hero/data').length
  const values=async()=> (await (await page.request.get(endpoint)).json()).data.values
  const magic=async()=> (await values()).items.sections[0].items[0].params.magic
  async function commit(x,y,type){
    const done=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint+'/data',{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    const events=result.request().postDataJSON().metadata.flatMap(row=>row.events)
    assert.equal(events.length,1)
    assert.equal(events[0].type,type)
    assert.equal(events[0].clientActionId,historyEvents.at(-1).clientActionId)
    await page.waitForTimeout(650)
    return events[0].data
  }
  await tap(58,390)
  await capture('last-pending')
  assert.equal(writes(),0)
  const rolled=await commit(169,700,'dice_roll')
  const lost=await magic()
  assert.equal(rolled.checkId,'check-amber')
  assert.equal(rolled.source.itemId,879)
  assert.equal(rolled.instanceUid,'amber')
  assert.equal(lost.lost,true)
  assert.equal(lost.last_charge_check.result,rolled.result.total)
  assert.equal(rolled.result.parts[0].rolls[0],rolled.result.total)
  await capture('last-lost')
  await tap(182,625)
  await capture('last-undo')
  await tap(128,519)
  assert.equal(writes(),1)
  await tap(182,625)
  const undo=await commit(250,519,'feature_state')
  assert.equal(undo.checkId,rolled.checkId)
  assert.equal((await magic()).lost,false)
  assert.equal((await magic()).resource_counts.sun,0)
  assert.equal((await magic()).last_charge_check.status,'undone')
  await tap(30,257)
  await tap(359,35)
  await tap(165,227)
  await capture('dawn-menu')
  await tap(192,215)
  await capture('dawn-preview')
  await tap(178,597)
  assert.equal(writes(),2)
  await tap(192,215)
  const dawn=await commit(275,598,'rest_completed')
  assert.equal(dawn.kind,'dawn')
  const rolledRow=dawn.recovery.find(r=>r.formula)
  assert.equal(rolledRow.formula,'1d4+1')
  assert.equal(rolledRow.rolled,rolledRow.dice[0]+1)
  assert.deepEqual([rolledRow.before,rolledRow.after,rolledRow.total],[3,4,4])
  assert.equal(dawn.recovery.find(r=>!r.formula).after,2)
  assert.deepEqual(dawn.cooldowns.map(c=>[c.uid,c.key,c.before,c.after]),[['amber','flash',1,0]])
  assert.equal((await magic()).resource_counts.sun,2)
  assert.equal((await magic()).use_cooldowns.flash,undefined)
  await capture('dawn-receipt')
  const loaded=page.waitForResponse(r=>r.url().split('?')[0]===url+'api/sessions/table/live'&&r.ok(),{timeout:15000})
  await page.goto(url+'#/sessions/table?view=events')
  await page.reload()
  await loaded
  await capture('dawn-chronicle',1900)
  for(const width of [834,1440]){
    await page.setViewportSize({width,height:915})
    await capture('dawn-chronicle-'+width)
  }
  assert.equal(writes(),3)
  assert.equal(historyEvents.length,3)
  assert.equal(new Set(historyEvents.map(e=>e.clientActionId)).size,3)
}
