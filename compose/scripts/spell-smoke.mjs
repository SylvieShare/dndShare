import assert from 'node:assert/strict'

// This local scenario spends exactly one slot and ends only the resulting concentration.
export async function spellSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/hero')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(480)
  }
  async function perform(action,x,y) {
    const wait = page.waitForResponse(r=>r.request().method()==='POST' &&
      r.url()===url+'api/char/hero/'+action,{timeout:8500})
    await tap(x,y)
    const result = await wait
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  const concentrationReads=()=>requests.filter(row=>row==='GET /char/hero/concentration').length
  assert.equal(concentrationReads(),0,'Opening the stats page must not query concentration')
  const opened=page.waitForResponse(r=>r.request().method()==='GET' &&
    r.url()===url+'api/char/hero/concentration',{timeout:8500})
  await tap(150,176)
  assert.ok((await opened).ok())
  await capture('spell-book')
  assert.equal(concentrationReads(),1,'One request for the selected book')
  // Fill and restore via the actual orbs, then verify the cast separately.
  const actionIds=new Set()
  async function setSlots(x,used,delta) {
    const saved=page.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===url+'api/char/hero/data')
    await tap(x,375)
    const result=await saved
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    const [event]=body.metadata[0].events
    assert.equal(event.type,'spell_slot_changed')
    assert.equal(event.sessionUuid,'table')
    assert.ok(event.clientActionId)
    assert(!actionIds.has(event.clientActionId))
    actionIds.add(event.clientActionId)
    assert.deepEqual(event.data.resourceChanges,[{key:'spell:long_rest:1',name:'Ячейка 1 круга',
      level:1,pool:'long_rest',delta,remaining:4-used,total:4}])
    const sheet=await (await page.request.get(url+'api/char/hero')).json()
    assert.equal(sheet.data.values.spells.slot_pools.long_rest[0].used,used)
  }
  await setSlots(133,3,-2)
  await setSlots(178,1,2)
  const first=requests.length
  // An old campaign link must not start another party's stream or charge its spell slot.
  const sheetBefore=await (await page.request.get(url+'api/char/hero')).json()
  async function book(suffix){
    await page.goto('about:blank')
    const joined=page.waitForResponse(r=>r.url()===url+'api/char/hero/sessions'&&r.ok())
    await page.goto(url+'#/char/hero?tab=spells'+suffix)
    await joined
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1700)
  }
  await book('&session=expired')
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,530)
  await page.waitForTimeout(600)
  await tap(114,615)
  await tap(120,314)
  await capture('spell-expired')
  await tap(308,884)
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')||row.startsWith('GET /sessions/table')),[])
  assert.deepEqual(await (await page.request.get(url+'api/char/hero')).json(),sheetBefore)
  await book('')
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,530)
  await page.waitForTimeout(600)
  await tap(114,615)
  await capture('spell-options')
  await tap(120,314)
  await capture('spell-targets')
  assert.ok(requests.slice(first).every(r=>r.startsWith('GET ')))
  const cast=await perform('spell-cast',308,884)
  assert.equal(cast.sessionUuid,'table')
  assert.equal(cast.optionKey,'light')
  assert.equal(cast.spendSlot,true)
  assert.equal(cast.pool,'long_rest')
  assert.equal(cast.castLevel,1)
  assert.equal(cast.spellId,96)
  assert.deepEqual(cast.targets,['self'])
  assert.ok(cast.clientActionId)
  await page.waitForTimeout(600)
  await page.mouse.move(150,520)
  await page.mouse.wheel(0,-1200)
  await page.waitForTimeout(600)
  await capture('spell-concentration')
  await tap(292,343)
  const ended=await perform('concentration',270,504)
  assert.equal(ended.endId,'90cb50e9-38d4-40ab-812a-1e4ffb2b364d')
  assert.equal(ended.version,cast.version+1)
  const slots=await page.evaluate(async()=> (await (await fetch('/api/char/hero')).json()).data.values.spells.slot_pools)
  assert.equal(slots.long_rest[0].used,2)
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),
    ['POST /char/hero/spell-cast','POST /char/hero/concentration'])
  // The attack metric opens the full roll editor in one tap.
  await page.goto(url+'#/char/hero?tab=spells')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,530)
  await page.waitForTimeout(600)
  await tap(120,710)
  await tap(175,807)
  await capture('spell-attack-editor')
  const attack = await perform('dice-roll',330,883)
  assert.equal(attack.prepared.request.spellKey,'spark')
  assert.equal(attack.prepared.mode,'advantage')
  assert.equal(attack.prepared.flat,6)
  await capture('spell-attack-result')
}

export async function groupCastSmoke(page,url,capture,requests,resolveCast){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const actor=url+'api/char/hero'
  const endpoint=actor+'/spell-cast'
  const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok())
  await page.goto(url+'#/char/hero?tab=spells')
  await ready
  await page.waitForTimeout(1700)
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(640)}
  const writes=()=>requests.filter(r=>!r.startsWith('GET '))
  const read=async()=> (await (await page.request.get(actor)).json())
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,1000)
  await page.waitForTimeout(900)
  await capture('cast-list')
  await tap(114,615)
  await capture('cast-menu')
  await tap(120,314)
  await capture('cast-targets')
  assert.deepEqual(writes(),[])
  await tap(126,644)
  await tap(341,696)
  await tap(111,760)
  await tap(326,883)
  assert.deepEqual(writes(),[],'condition is mandatory')
  await tap(346,561)
  await tap(111,812)
  await tap(342,696)
  await capture('cast-maximum')
  for(const width of [834,1440,390]){
    await page.setViewportSize({width,height:915})
    await capture('cast-selected-'+width,1200)
  }
  let first
  await page.route(endpoint,async route=>{
    first=route.request().postData()
    const saved=await route.fetch()
    assert.ok(saved.ok())
    await route.abort('failed')
  },{times:1})
  await tap(312,884)
  await capture('cast-no-ack',1200)
  assert.ok(first)
  const packet=JSON.parse(first)
  assert.deepEqual(packet.targets,['self','peer-0'])
  assert.equal(packet.dmCount,1)
  assert.equal(packet.sessionUuid,'table')
  assert.equal(packet.optionKey,'light')
  assert.equal(packet.manual,false)
  assert.equal(packet.spendSlot,true)
  assert.ok(packet.clientActionId)
  assert.ok(!('conditionsMet' in packet))
  const after=await read()
  assert.equal(after.version,packet.version+1)
  assert.equal(after.data.values.spells.slot_pools.long_rest[0].used,2)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('cast-reload',2100)
  const retry=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===endpoint,{timeout:8500})
  await tap(329,172)
  const receipt=await retry
  assert.ok(receipt.ok())
  assert.equal(receipt.request().postData(),first)
  const data=await receipt.json()
  assert.deepEqual(data.transfers.map(t=>t.recipientName),['Мирра','Мастер'])
  assert.deepEqual(await read(),after)
  assert.deepEqual(writes(),['POST /char/hero/spell-cast','POST /char/hero/spell-cast'])
  await capture('cast-ack')
  await tap(150,856)
  await capture('cast-details')
  const refresh=page.waitForResponse(r=>r.request().method()==='GET'&&r.url()===actor+'/concentration',{timeout:8500})
  resolveCast()
  const graph=(await (await refresh).json()).concentration
  assert.deepEqual(graph.effects.map(e=>e.target.name),['Аделина','Страж'])
  await capture('cast-decisions')
  await tap(288,564)
  await capture('cast-concentration')
  assert.deepEqual(await read(),after)
  await tap(310,343)
  const ended=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===actor+'/concentration',{timeout:8500})
  await tap(271,505)
  const end=await ended
  assert.ok(end.ok())
  assert.equal(end.request().postDataJSON().endId,graph.id)
  assert.equal((await end.json()).concentration,null)
  assert.equal((await read()).data.values.spells.slot_pools.long_rest[0].used,2)
  assert.deepEqual(writes(),['POST /char/hero/spell-cast','POST /char/hero/spell-cast','POST /char/hero/concentration'])
  await capture('cast-ended')
  // An owner can still apply to self, but not submit offers while interactions are off.
  await page.route(url+'api/sessions/table',async route=>{
    const room=await (await route.fetch()).json()
    room.session.settings={interactions:{spells:false}}
    await route.fulfill({json:room})
  })
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,1000)
  await page.waitForTimeout(900)
  await tap(114,615)
  await tap(120,314)
  await capture('cast-restricted')
  assert.equal(writes().length,3)
}

export async function spellCreationSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const actor=url+'api/char/hero'
  const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok())
  await page.goto(url+'#/char/hero?tab=spells')
  await ready
  await page.waitForTimeout(1700)
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(640)}
  await page.mouse.move(120,600)
  await page.mouse.wheel(0,1000)
  await page.waitForTimeout(900)
  await tap(114,645)
  await capture('creation-spell-menu')
  await tap(125,385)
  await capture('creation-spell-target')
  await tap(310,881)
  await tap(338,810)
  await tap(118,692)
  await page.keyboard.press('Control+a')
  await page.keyboard.insertText('4')
  await page.waitForTimeout(500)
  await capture('creation-spell-limit')
  assert.ok(requests.every(r=>r.startsWith('GET ')))
  await page.keyboard.press('Control+a')
  await page.keyboard.insertText('2')
  await page.waitForTimeout(500)
  await capture('creation-spell-ready')
  const done=page.waitForResponse(r=>r.url()===actor+'/spell-cast'&&r.request().method()==='POST',{timeout:8500})
  await tap(330,882)
  const response=await done
  assert.ok(response.ok())
  const body=response.request().postDataJSON()
  assert.equal(body.creationKey,'rations')
  assert.equal(body.createdCount,2)
  assert.equal(body.optionKey,'')
  assert.deepEqual(body.targets,['self'])
  assert.equal(body.dmCount,0)
  assert.equal(body.spendSlot,true)
  const sheet=(await (await page.request.get(actor)).json()).data.values
  assert.equal(sheet.items.sections[0].items.find(i=>i.uid==='created').count,2)
  assert.equal(sheet.spells.slot_pools.long_rest[0].used,2)
  assert.deepEqual(requests.filter(r=>!r.startsWith('GET ')),['POST /char/hero/spell-cast'])
  await tap(130,851)
  await capture('creation-spell-receipt')
}

export async function grantVisibilitySmoke(root,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const browser=root.context().browser()
  async function snapshot(tab,mode){
    const page=mode==='inactive'?root:await browser.newPage({locale:'ru-RU',serviceWorkers:'block'})
    try{
      await page.setViewportSize({width:390,height:915})
      if(mode!=='inactive')await page.route(url+'api/char/hero',async route=>{
        const response=await route.fetch()
        const json=await response.json()
        const values=json.data.values
        if(mode==='removed')values.spells.grants=[]
        else values.items.equipped[0].params.magic.attuned=true
        await route.fulfill({response,json})
      })
      await page.goto('about:blank')
      const loaded=page.waitForResponse(r=>r.url()===url+'api/char/hero/sessions'&&r.ok())
      await page.goto(url+'#/char/hero?tab='+tab)
      await loaded
      await page.waitForSelector('canvas')
      await page.waitForTimeout(2000)
      if(mode==='inactive')await capture('inactive-'+tab)
      // Compare only the list, excluding the moving liquid in the slot bar.
      const y=tab==='spells'?414:220
      return await page.screenshot({clip:{x:14,y,width:360,height:860-y}})
    }finally{if(page!==root)await page.close()}
  }
  for(const tab of ['spells','combat']){
    const inactive=await snapshot(tab,'inactive')
    assert.ok(inactive.equals(await snapshot(tab,'removed')),tab+' displays an inactive grant')
    assert.ok(!inactive.equals(await snapshot(tab,'active')),tab+' did not display the active grant')
  }
  assert.ok(!requests.some(r=>r.startsWith('PATCH /char/hero/data')))
}

export async function spellChargeSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const actor=url+'api/char/hero'
  const read=async()=> (await (await page.request.get(actor)).json()).data.values
  const amounts=state=>state.items.equipped.map(entry=>entry.params.magic.resource_counts.moon)
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:55});await page.waitForTimeout(650)}
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok())
  await page.goto(url+'#/char/hero?tab=combat&session=table')
  await ready
  await capture('charge-source',2300)
  const start=await read()
  assert.deepEqual(amounts(start),[4,2])
  await tap(165,522)
  await capture('charge-menu')
  const saved=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:8500})
  await tap(175,632)
  const response=await saved
  assert.ok(response.ok())
  const packet=response.request().postDataJSON()
  const event=packet.metadata[0].events[0]
  assert.equal(packet.metadata[0].events.length,1)
  assert.equal(event.type,'resource_used')
  assert.equal(event.data.instanceUid,'second')
  assert.equal(event.data.resourceChanges[0].delta,-2)
  assert.equal(event.data.remaining,0)
  const end=await read()
  assert.deepEqual(amounts(end),[4,0])
  assert.deepEqual(end.spells,start.spells)
  await capture('charge-spent')
  await tap(165,522)
  await capture('charge-empty')
  await tap(175,632)
  await page.keyboard.press('Escape')
  await page.goto(url+'#/char/hero?tab=spells&session=table')
  await capture('charge-book',1400)
  assert.deepEqual(amounts(await read()),[4,0])
  assert.equal(requests.filter(row=>row==='PATCH /char/hero/data').length,1)
}

// Open from a warm local document while the newer revision is still in flight.
export async function slotRefreshSmoke(page,url,capture,requests,actor){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const endpoint=url+'api/char/hero'
  const route=url+'#/char/hero?tab=combat'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:45});await page.waitForTimeout(600)}
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===endpoint+'/sessions'&&r.ok())
  await page.goto(route)
  await ready
  await page.waitForTimeout(1800)
  await page.goto('about:blank')
  const replacing=process.argv.includes('--replace-entry')
  const gate=Promise.withResolvers()
  await page.route(endpoint,async request=>{await gate.promise;await request.continue()},{times:1})
  const refreshed=page.waitForResponse(r=>r.url()===endpoint&&r.ok())
  await page.goto(route,{waitUntil:'domcontentloaded'})
  await page.waitForSelector('canvas')
  await capture('slots-cached',2000)
  const controls=()=>page.screenshot({clip:{x:12,y:849,width:365,height:64}})
  const closed=await controls()
  await tap(144,455)
  await capture('slots-menu')
  await tap(150,655)
  await capture('slots-before',1100)
  assert.ok(!closed.equals(await controls()),'cast controls must be open before the refresh')
  if(replacing)actor.data.values.spells.tabs[0].spells[0].id=53
  else actor.data.values.spells.slot_pools.short_rest[0].used=1
  actor.version++
  gate.resolve()
  await refreshed
  await capture(replacing?'slots-replaced':'slots-after',1700)
  assert.equal(closed.equals(await controls()),replacing,'only a replacement should close the old confirmation')
  await tap(304,883)
  assert.equal(requests.filter(r=>r==='POST /char/hero/spell-cast').length,0)
  if(replacing){
    assert.equal(actor.data.values.spells.slot_pools.long_rest[0].used,1)
    assert.equal(actor.data.values.spells.slot_pools.short_rest[0].used,0)
    return
  }
  await tap(235,654)
  await capture('slots-choice')
  await tap(122,752)
  await capture('slots-confirm')
  const cast=page.waitForResponse(r=>r.url()===endpoint+'/spell-cast',{timeout:8500})
  await tap(304,883)
  const response=await cast
  assert.ok(response.ok())
  const packet=response.request().postDataJSON()
  assert.equal(packet.pool,'long_rest')
  assert.equal(packet.spendSlot,true)
  assert.equal(actor.data.values.spells.slot_pools.long_rest[0].used,2)
  assert.equal(actor.data.values.spells.slot_pools.short_rest[0].used,1)
  assert.equal(requests.filter(r=>r==='POST /char/hero/spell-cast').length,1)
}
