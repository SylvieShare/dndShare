import assert from 'node:assert/strict'

export async function manualNpcSmoke(page,url,capture,red){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const label=red?'npc-red':'npc-dnd'
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(450)}
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table?view=combat')
  await page.waitForSelector('canvas')
  await capture(label+'-start',2400)
  if(process.argv.includes('--group-vitals')){
    await tap(144,271)
    await tap(158,386)
    await tap(275,386)
    await tap(146,582)
    await capture('group-vitals-body',1300)
    const clip=(x,y,width,height)=>page.screenshot({clip:{x,y,width,height}})
    const armor=()=>clip(265,78,99,124)
    const hp=()=>clip(95,203,269,29)
    const body=await armor(),unchanged=await hp()
    await tap(270,282)
    await capture('group-vitals-head',650)
    assert.ok(!body.equals(await armor()),'target armor should change when selecting the head')
    assert.ok(unchanged.equals(await hp()),'a zone change must not alter health')
    for(const [width,height] of [[320,680],[834,1112],[1440,900],[390,915]]){
      await page.setViewportSize({width,height})
      await capture('group-vitals-'+width,790)
    }
    assert.ok(unchanged.equals(await hp()),'health should survive the width change')
    return
  }
  await tap(72,338)
  await capture(label+'-form',700)
  const fill=async(x,y,text)=>{
    await tap(x,y)
    await page.keyboard.press('Control+a')
    await page.keyboard.insertText(text)
    await page.waitForTimeout(200)
  }
  if(red){
    await fill(94,138,'Sentinel')
    await fill(94,204,'8')
    await fill(248,204,'23')
    await fill(94,265,'11')
    await fill(249,265,'7')
    await fill(193,352,'9')
    await fill(112,619,'On duty')
  }else{
    await fill(94,276,'Sentinel')
    await fill(95,342,'8')
    await fill(244,342,'23')
    await fill(132,410,'16')
    await fill(123,477,'On duty')
  }
  await capture(label+'-filled')
  for(const [width,height] of [[320,640],[834,1112],[1440,900],[390,915]]){
    await page.setViewportSize({width,height})
    await capture(label+'-form-'+width,650)
  }
  const endpoint=url+'api/sessions/table/encounter'
  const saved=page.waitForResponse(r=>r.url()===endpoint&&r.request().method()==='PATCH',{timeout:8500})
  await tap(279,red?824:685)
  const response=await saved
  assert.ok(response.ok())
  const rows=response.request().postDataJSON().patches.find(p=>p.path[0]==='combatants').value
  const created=rows.find(row=>row.override?.name==='Sentinel')
  assert.equal(created.hpCurrent,8)
  assert.equal(created.override.hp,23)
  assert.equal(created.override.ac,red?11:16)
  assert.equal(created.override.description,'On duty')
  if(red){
    assert.deepEqual(created.override.redArmor,{body:11,head:7})
    assert.equal(created.override.redStats.REF,9)
    assert.equal(Object.keys(created.override.redStats).length,10)
  }else assert.ok(!created.override.redArmor&&!created.override.redStats)
  await capture(label+'-reserve',1100)
  await tap(311,red?682:742)
  await capture(label+'-menu')
  await tap(144,red?263:323)
  await capture(label+'-details',700)
  await tap(334,886)
  await tap(174,red?725:783)
  await capture(label+'-calculator')
  if(red){
    await tap(90,385)
    await capture(label+'-options')
    await tap(251,218)
    await tap(195,284)
    await tap(237,597)
    await capture(label+'-head')
    const preview=()=>page.screenshot({clip:{x:26,y:765,width:156,height:22}})
    const beforeResize=await preview()
    for(const [width,height] of [[320,640],[834,1112],[1440,900],[390,915]]){
      await page.setViewportSize({width,height})
      await capture(label+'-options-'+width,850)
    }
    assert.ok(beforeResize.equals(await preview()),'head selection and the formula must survive resizing')
  }
  const restored=await (await page.request.get(endpoint)).json()
  assert.deepEqual(restored.data.combatants.find(row=>row.uid===created.uid),created)
}
