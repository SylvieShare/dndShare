import assert from 'node:assert/strict'

// Mirrors the level-five armor, proficiency and expertise cases in Vue participantDefenses.test.js.
export function defenseFixture(data){
  const [player]=data.party.participants
  Object.assign(player,{role:'player',templateName:'DND5',version:1,sourceVersion:'2014',sourceVersionId:1})
  const values=player.data.values
  Object.assign(values,{lvl:{level:5},prof_bonus:{auto:true},DEX:{value:14},
    WIS:{value:16,skills:{10:{up:1,roll_mode:'advantage'}}},
    INT:{value:14,skills:{9:{up:2,bonuses:[{value:1}]}}},
    items:{equipped:[{uid:'mail',item_id:481},{uid:'shield',item_id:482}],sections:[]}})
  data.items.push({id:481,typeId:12,name:'Кольчуга',data:{armor:{ac:16,use_dex:false}}},
    {id:482,typeId:12,name:'Щит',data:{armor:{shield:true,shield_bonus:2}}})
  data.party.participants.push({...player,charId:28,charUuid:'second',data:{values:{
    name:'Руна',hp:{current:18,max:{base:22}},lvl:{level:5},DEX:{value:14},INT:values.INT,
    WIS:values.WIS,abilities_class:[{id:483}],
  }}})
  data.items.push({id:483,typeId:4,name:'Наблюдатель',data:{derived_effects:[
    {kind:'skill_proficiency',skill_ids:[10],rank:2},
    {kind:'skill_bonus',skill_ids:[10],value:2},
    {kind:'roll_mode',skill_ids:[10],mode:'advantage'},
  ]}})
}

export async function participantDefensesSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const loaded=page.waitForResponse(r=>r.url()===url+'api/sessions/table/encounter'&&r.ok(),{timeout:11000})
  const start=requests.length
  await page.goto(url+'#/sessions/table?view=combat')
  await loaded
  await capture('defense-combat',1800)
  await page.mouse.click(147,272,{delay:60})
  await capture('defense-reserve',1100)
  await page.mouse.click(180,558,{delay:60})
  await capture('defense-reserve-actions',580)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(300)
  await page.mouse.click(112,32,{delay:60})
  await capture('defense-party',1400)
  const panel=()=>page.screenshot({clip:{x:64,y:418,width:288,height:280}})
  const closed=await panel()
  await page.mouse.click(295,777,{delay:65})
  await capture('defense-details',800)
  assert.ok(!closed.equals(await panel()),'defense details did not open')
  assert.match(page.url(),/sessions\/table/)
  await page.mouse.click(8,175,{delay:60})
  await page.waitForTimeout(500)
  await page.mouse.move(132,698)
  await page.mouse.wheel(0,600)
  await page.waitForTimeout(800)
  for(const width of [320,834,1440]){
    await page.setViewportSize({width,height:915})
    await capture('defense-party-'+width,850)
  }
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table?view=combat')
  await capture('defense-overlay-entry',850)
  await page.mouse.click(271,88,{delay:60})
  await capture('defense-overlay-reserve',700)
  assert.ok(!requests.slice(start).some(row=>row.startsWith('GET /char/')||row.startsWith('PATCH ')))
}
