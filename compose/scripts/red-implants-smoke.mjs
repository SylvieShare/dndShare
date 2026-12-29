import assert from 'node:assert/strict'
import fs from 'node:fs'

export function configureRedImplants(data){
  const values=data.runner.data.values
  values.humanity={current:39,adjustments:[]}
  values.cyberware.installations=[
    {uid:'arm',key:'cyberware-cyberarm',location:'Правая'},
    {uid:'pop',key:'cyberware-popup-ranged-weapon',parentUid:'arm'},
  ]
  values.inventory.entries=[
    {uid:'weapon',key:'cyberware-popup-ranged-weapon',count:1,equipped:true,loaded:8,ammoUid:'pack',linkedCyberUid:'pop'},
    {uid:'pack',key:'ammo-medium-pistol-basic',count:2},
  ]
  const core=JSON.parse(fs.readFileSync(new URL('../../internal/cyberpunkred/core.json',import.meta.url)))
  data.extraRedItems=['cyberware-cyberarm','cyberware-popup-ranged-weapon','ammo-medium-pistol-basic'].map((key,i)=>{
    const row=core.items.find(x=>x.key===key)
    return {id:1200+i,typeId:20,name:row.name,data:{red_key:key,red_kind:row.kind,facts:row.facts}}
  })
}

export async function redImplantsSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const actor=url+'api/char/runner'
  const read=async()=> (await (await page.request.get(actor)).json()).data.values
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  const writes=()=>requests.filter(r=>r==='PATCH /char/runner/data').length
  const commit=async(x,y)=>{
    const done=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return result.request().postDataJSON().patches.map(row=>row.path.join('.')).sort()
  }
  const open=async(width,height,tab='cyberware')=>{
    await page.setViewportSize({width,height})
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:17000})
    await page.goto(url+'#/char/runner?tab='+tab)
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1800)
  }
  await open(390,915)
  await capture('implants-initial')
  await tap(144,306)
  await capture('implants-therapy')
  await tap(128,438)
  await page.keyboard.type('25')
  await capture('implants-too-much')
  await page.keyboard.press('Backspace')
  await page.keyboard.type('4')
  await capture('implants-clamped')
  assert.equal(writes(),0)
  assert.deepEqual(await commit(275,590),['values.humanity'])
  assert.equal((await read()).humanity.current,56)
  await open(834,1100)
  await capture('implants-wide')
  await tap(158,526)
  await capture('implants-blocked')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  assert.equal(writes(),1)
  assert.deepEqual(await commit(78,526),['values.cyberware'])
  const disabled=await read()
  assert.equal(disabled.cyberware.installations[0].disabled,true)
  assert.equal(disabled.humanity.current,56)
  await capture('implants-disabled')
  await open(390,915,'inventory')
  await capture('implants-linked-gun')
  await open(834,1100)
  await commit(75,557)
  await capture('implants-enabled')
  await tap(162,733)
  await capture('implants-remove')
  assert.deepEqual(await commit(637,603),['values.cyberware','values.inventory'])
  await open(390,915)
  await capture('implants-after')
  const after=await read()
  assert.deepEqual(after.inventory.entries,[{uid:'pack',key:'ammo-medium-pistol-basic',count:10}])
  assert.equal(after.cyberware.installations.length,1)
  assert.equal(after.cyberware.installations[0].disabled,false)
  assert.deepEqual(after.humanity,disabled.humanity)
  assert.deepEqual(after.economy,disabled.economy)
  assert.equal(writes(),4)
  assert.ok(!requests.some(r=>r.endsWith('/red-roll')))
}
