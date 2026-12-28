import assert from 'node:assert/strict'

export function trainingFixture(data){
  const job=data.items.find(row=>row.id===51)
  data.items.push({...job,id:9912,name:'Бард',nameEn:'Bard',data:{hit_die:'d8',
    skill_choice:{from:[1,2]},tool_prof_choice:{from:[300,301]}}})
  Object.assign(job,{name:'Плут',nameEn:'Rogue',data:{hit_die:'d8'}})
  const values=data.hero.data.values
  values.classes[0].name='Плут'
  values.CHA.value.base=15
  values.proficiencies={'Инструменты':['Флейта']}
  values.STR.skills={'1':{up:1}}
  delete values.spells
  data.reviewSuggests={
    5:[[300,'Флейта'],[301,'Лира'],[303,'Инструменты кузнеца']].map(([id,value])=>({id,value,typeId:5})),
    15:[[1,'Атлетика'],[2,'Акробатика'],[3,'Скрытность']].map(([id,value])=>({id,value,typeId:15})),
  }
}

// The fixture has a non-default tab key, one known spell and a spent slot.
export function progressionFixture({items,hero}) {
  const job=items.find(i=>i.id===51)
  Object.assign(job.data,{caster_progression:'full',
    spellcasting:{ability:6,selection_mode:'known',known_progression:[{level:5,spells:1,cantrips:1}]},
    granted_spells:[{level:5,spell:9713}]})
  const base=items.find(i=>i.id===96)
  Object.assign(items.find(i=>i.id===53).data,{lvl:0,classes:[51]})
  for(const [id,name] of [[9712,'Звёздный луч'],[9713,'Лунный мост']]){
    items.push({...base,id,name,data:{lvl:1,classes:id===9712?[51]:[777]}})
  }
  const book=hero.data.values.spells
  book.tabs[0].class_item_id=51
  book.tabs[0].mode='known'
  book.slot_pools.long_rest.push({level:2,total:3,used:1})
}

export async function levelSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const endpoint=url+'api/char/hero/data'
  const current=async()=> (await (await page.request.get(url+'api/char/hero')).json()).data.values
  const original=await current()
  await page.goto(url+'#/char/hero')
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2400)
  await tap(359,32)
  await capture('level-menu')
  await tap(178,184)
  await capture('level-health',1600)
  if(process.argv.includes('--level-training')){
    await tap(152,591)
    await capture('level-training-classes')
    await tap(138,737)
    await capture('level-training-picked')
    await tap(133,503)
    await capture('level-training-skills')
    await tap(96,604)
    await tap(94,659)
    await capture('level-training-chosen')
    await tap(140,557)
    await capture('level-training-tools')
    await tap(96,661)
    await tap(82,715)
    await capture('level-training-ready')
    assert.deepEqual(await current(),original)
    for(const [width,height] of [[834,1100],[1440,980],[390,915]]){
      await page.setViewportSize({width,height})
      await capture('level-training-'+width,2200)
    }
    const [saved]=await Promise.all([
      page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:8500}),
      tap(310,881),
    ])
    assert.ok(saved.ok())
    const updated=await current()
    assert.equal(updated.lvl.level,5)
    assert.deepEqual(updated.classes.map(row=>[row.id,row.level]),[[51,4],[9912,1]])
    assert.equal(updated.DEX.skills['2'].up,1)
    assert.equal(updated.STR.skills['1'].up,1)
    assert.deepEqual(updated.proficiencies['Инструменты'],['Флейта','Лира'])
    assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,1)
    await capture('level-training-done')
    return
  }
  if(process.argv.includes('--level-magic')){
    await capture('level-magic')
    await tap(310,812)
    await tap(304,812)
    await capture('level-replace')
    await tap(120,754)
    await capture('level-replaced')
    await tap(289,806)
    await capture('level-replacement-cancelled')
    assert.deepEqual((await current()).spells,original.spells)
    await tap(310,812)
    await tap(304,812)
    await tap(120,754)
    assert(!requests.some(r=>r.startsWith('PATCH ')))
    const sent=page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:8500})
    await tap(310,881)
    assert.ok((await sent).ok())
    const updated=await current()
    assert.equal(updated.lvl.level,5)
    assert.equal(updated.spells.tabs[0].key,'bard')
    assert.deepEqual(updated.spells.tabs[0].spells.map(entry=>entry.id),[53,9712])
    assert.equal(updated.spells.tabs[0].spells[0].key,original.spells.tabs[0].spells[0].key)
    const granted=updated.spells.grants.filter(g=>g.id===9713)
    assert.equal(granted.length,1)
    assert.equal(granted[0].tab_key,'bard')
    assert.deepEqual(updated.spells.slot_pools.long_rest.map(s=>[s.level,s.total,s.used]),[[1,4,1],[2,3,1],[3,2,0]])
    assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,1)
    return
  }
  if(process.argv.includes('--level-layout')){
    for(const [width,height] of [[834,1100],[1440,980]]){
      await page.setViewportSize({width,height})
      await capture('level-'+width,1200)
    }
    assert(!requests.some(r=>r.startsWith('PATCH ')))
    return
  }
  const plain=process.argv.includes('--only-level')
  if(plain){
    await tap(143,537)
    await capture('level-only')
  }else{
    await tap(147,742)
    await capture('level-before-roll')
    await tap(308,881)
    assert(!requests.some(r=>r.startsWith('PATCH ')))
    await tap(186,806)
    await capture('level-rolled')
    await tap(182,882)
    assert(!requests.some(r=>r.startsWith('PATCH ')))
    await tap(359,32)
    await tap(178,184)
    await page.waitForTimeout(1100)
    await tap(234,742)
    await capture('level-manual')
    await tap(100,772)
    await page.keyboard.press('Control+a')
    await page.keyboard.type('9')
    await capture('level-input')
  }
  assert(!requests.some(r=>r.startsWith('PATCH ')))
  const result=page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:8500})
  await tap(310,880)
  await capture(plain?'level-only-done':'level-done',1000)
  const response=await result
  assert.ok(response.ok())
  const patches=response.request().postDataJSON().patches
  const values=Object.fromEntries(patches.map(p=>[p.path.join('.'),p.value]))
  assert.equal(values['values.lvl'].level,5)
  if(plain){
    assert.equal(patches.length,1)
  }else{
    assert.equal(values['values.classes'][0].level,5)
    const hp=values['values.hp']
    assert.equal(hp.max.base,38)
    assert.equal(hp.current,30)
    assert.equal(hp.temp,2)
    assert.equal(hp.history.at(-1).gain,9)
    assert.deepEqual(hp.hitDice,[{die:'d8',total:5,used:0}])
  }
  assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,1)
  await tap(359,32)
  await tap(173,317)
  await capture('level-history')
  const history=async y=>{
    const saved=page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:8500})
    await tap(188,y)
    assert.ok((await saved).ok())
    await page.waitForTimeout(900)
  }
  await history(409)
  const restored=await current()
  for(const key of ['lvl','classes','hp','spells','abilities_class'])assert.deepEqual(restored[key],original[key])
  await tap(359,32)
  await tap(173,317)
  await history(450)
  const repeated=await current()
  assert.equal(repeated.lvl.level,5)
  assert.deepEqual(repeated.hp,plain?original.hp:values['values.hp'])
  assert.deepEqual(repeated.classes,plain?original.classes:values['values.classes'])
  assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,3)
}
