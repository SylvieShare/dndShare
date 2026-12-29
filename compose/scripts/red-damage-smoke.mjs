import assert from 'node:assert/strict'

export function configureRedDamage(data){
  const values=data.runner.data.values
  values.humanity.current=54
  values.roles.find(r=>r.key==='solo').choices.damageDeflection=2
  values.inventory.entries.push({key:'armor-test',uid:'armor',equipped:true,count:1})
  values.cyberware.installations.push({key:'cyberware-skin-weave',uid:'skin'})
  data.extraRedItems=[
    {id:93,typeId:20,name:'Бронекуртка',data:{red_key:'armor-test',red_kind:'armor',facts:{bodySP:11,headSP:0}}},
    {id:94,typeId:20,name:'Бронированная кожа',data:{red_key:'cyberware-skin-weave',red_kind:'cyberware',facts:{price:500,humanity:7,humanityRoll:'2d6'}}},
  ]
}

export async function redDamageSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const actor=url+'api/char/runner'
  const read=async()=> (await (await page.request.get(actor)).json()).data.values
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  const writes=()=>requests.filter(r=>r==='PATCH /char/runner/data').length
  const commit=async(x,y)=>{
    const done=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:9000})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return result.request().postDataJSON().patches.map(row=>row.path.join('.')).sort()
  }
  const open=async(tab,width,height)=>{
    await page.setViewportSize({width,height})
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:17000})
    await page.goto(url+'#/char/runner?tab='+tab)
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1800)
  }
  await open('combat',390,915)
  await capture('red-combat-phone')
  await tap(97,505)
  await capture('red-damage-empty')
  await tap(242,382)
  await tap(195,450)
  await tap(193,523)
  await tap(108,311)
  await page.keyboard.type('12')
  await capture('red-damage-preview')
  assert.equal(writes(),0)
  assert.deepEqual(await commit(266,735),['values.combat','values.cyberware','values.health'])
  const after=await read()
  assert.equal(after.health.current,23)
  assert.ok(after.combat.damageDeflectionUsed)
  assert.equal(after.cyberware.installations.find(r=>r.uid==='skin').ablation.head,1)
  assert.equal(after.inventory.entries.find(r=>r.uid==='armor').ablation,undefined)
  await capture('red-combat-wounded')
  await open('cyberware',390,915)
  await capture('red-implants-phone')
  await open('combat',834,1100)
  await capture('red-combat-tablet')
  await tap(100,414)
  await capture('red-damage-wide')
  await tap(252,411)
  await page.keyboard.type('16')
  await capture('red-damage-wide-preview')
  assert.deepEqual(await commit(631,790),['values.cyberware','values.health','values.inventory'])
  const injured=await read()
  assert.equal(injured.health.current,18)
  assert.deepEqual(injured.cyberware.installations.find(r=>r.uid==='skin').ablation,{head:1,body:1})
  assert.equal(injured.inventory.entries.find(r=>r.uid==='armor').ablation.body,1)
  await tap(540,410)
  await page.waitForURL(url+'#/char/runner/print',{timeout:5000})
  await capture('red-combat-print')
  await tap(80,53)
  await page.waitForURL(url+'#/char/runner?tab=combat',{timeout:5000})
  await open('cyberware',834,1100)
  await capture('red-implants-tablet')
  assert.deepEqual(await commit(153,810),['values.cyberware'])
  const repaired=await read()
  assert.deepEqual(repaired.cyberware.installations.find(r=>r.uid==='skin').ablation,{head:0,body:0})
  assert.deepEqual(repaired.inventory,injured.inventory)
  assert.deepEqual(repaired.health,injured.health)
  assert.deepEqual(repaired.humanity,injured.humanity)
  await open('inventory',834,1100)
  await capture('red-equipment-tablet')
  await tap(141,569)
  await capture('red-armor-edit')
  await tap(576,427)
  assert.deepEqual(await commit(621,737),['values.inventory'])
  await open('combat',390,915)
  const final=await read()
  assert.equal(final.health.current,18)
  assert.equal(final.inventory.entries.find(r=>r.uid==='armor').ablation.body,0)
  assert.deepEqual(final.cyberware,repaired.cyberware)
  assert.deepEqual(final.economy,after.economy)
  assert.equal(writes(),4)
  await capture('red-combat-restored')
}
