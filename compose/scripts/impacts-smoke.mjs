import assert from 'node:assert/strict'

export async function impactSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(510)}
  await page.setViewportSize({width:390,height:915})
  const read=page.waitForResponse(r=>r.url()===root+'/encounter'&&r.ok())
  await page.goto(url+'#/sessions/table?view=combat')
  await read
  await page.waitForTimeout(1400)
  await tap(144,271)
  await tap(158,386)
  await tap(275,386)
  await capture('impact-menu')
  await tap(146,540)
  await capture('impact-picker')
  await tap(144,593)
  const write=page.waitForResponse(r=>r.url()===root+'/impacts'&&r.request().method()==='POST',{timeout:7200})
  await tap(187,807)
  const result=await write
  assert.ok(result.ok())
  const packet=result.request().postDataJSON()
  assert.equal(packet.amount,8)
  assert.ok(packet.clientActionId)
  assert.equal(packet.targets.length,2)
  assert.deepEqual(packet.targets.find(t=>t.target.kind==='npc').target,{kind:'npc',npcUid:'npc-1',encounterId:72})
  assert.deepEqual(packet.targets.find(t=>t.target.kind==='character').target,{kind:'character',charUuid:'hero'})
  const rows=(await result.json()).event.data.impacts
  assert.deepEqual(rows.map(row=>row.after.current).sort((a,b)=>a-b),[6,15])
  assert.ok(rows.every(row=>row.absorbed===2&&row.after.temp===0))
  await capture('impact-result')
  await tap(319,878)
  await capture('impact-updated')
  await tap(141,453)
  await capture('impact-npc-menu')
  const history=page.waitForResponse(r=>r.url()===root+'/encounter'&&r.ok())
  await tap(144,531)
  const stored=(await (await history).json()).data.combatants.find(row=>row.uid==='npc-1')
  assert.equal(stored.impactHistory.length,1)
  assert.equal(stored.hpCurrent,6)
  await capture('impact-history')
  for(const [name,width,height] of [['fold',710,845],['desktop',1440,940]]) {
    await page.setViewportSize({width,height})
    await capture('impact-history-'+name)
  }
  assert.equal(requests.filter(r=>r==='POST /sessions/table/impacts').length,1)
  assert.ok(!requests.some(r=>r.includes('PATCH /char/')||r==='PATCH /sessions/table/encounter'))
  await page.setViewportSize({width:390,height:915})
  await page.keyboard.press('Escape')
  await page.waitForTimeout(800)
  let lost
  await page.route(root+'/impacts',async route=>{
    lost=route.request().postData()
    const committed=await route.fetch()
    assert.ok(committed.ok())
    await route.abort()
  },{times:1})
  await tap(279,386)
  await tap(146,540)
  await tap(62,695)
  await tap(186,806)
  await capture('impact-uncertain')
  assert.ok(lost)
  // Another GM client applies a newer hit while the receipt for the first one is missing.
  const second=await page.request.post(root+'/impacts',{data:{
    clientActionId:'7030fac7-eb50-4a81-913c-f374c9700002',amount:3,
    targets:[{target:{kind:'character',charUuid:'hero'}}],
  }})
  assert.equal((await second.json()).event.data.impacts[0].after.current,11)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('impact-resume',1700)
  const repeated=page.waitForResponse(r=>r.url()===root+'/impacts'&&r.request().method()==='POST',{timeout:8000})
  await tap(96,264)
  const receipt=await repeated
  assert.ok(receipt.ok())
  assert.equal(receipt.request().postData(),lost)
  const scene=await (await page.request.get(root+'/encounter')).json()
  const actor=scene.data.combatants.find(row=>row.uid==='npc-1')
  assert.equal(actor.hpCurrent,5)
  assert.equal(actor.impactHistory.length,2)
  await capture('impact-recovered')
  assert.equal((await receipt.json()).event.data.impacts.find(row=>row.key==='char:hero').after.current,14)
  async function roster(label){
    await tap(144,271)
    await capture(label,1100)
    return page.screenshot({clip:{x:299,y:588,width:67,height:25}})
  }
  await tap(319,878)
  const recovered=await roster('impact-latest')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  const fresh=await roster('impact-reloaded')
  assert.ok(recovered.equals(fresh),'an old receipt must not overwrite live character health')
}
