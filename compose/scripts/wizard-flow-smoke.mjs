import {createsCharacter,creationResponse} from './wizard-requests.mjs'
import assert from 'node:assert/strict'
import {waitForCanvasLabel,waitForPrimaryAction} from './canvas-actions.mjs'
import {redFixture} from './red-fixture.mjs'

export function wizardFixture(data){
  if(process.argv.includes('--wizard-rollup')){
    Object.assign(data.items.find(i=>i.id===54).data,{
      race_ids:[50],hp_bonuses:[{per_level:1},{base:25,level:2}],
      defenses:[{kind:'resistance',damage_type:5}],
      derived_effects:[{kind:'speed_bonus',value:5}],
    })
    data.items.find(i=>i.id===50).data.speed=30
    data.items.find(i=>i.id===55).data.hp_bonuses=[{per_level:2}]
  }
  if(process.argv.includes('--edition-2024')){
    for(const item of data.items)item.compatibility=[{sourceVersionId:2,status:'native'}]
    data.items.find(i=>i.id===52).data.origin_feat_id=55
    data.items.find(i=>i.id===55).data.category='origin'
  }
  if(process.argv.includes('--wizard-background')){
    if(!data.types.some(t=>t.id===2))data.types.push({id:2,name:'Снаряжение',countItems:2})
    data.items.push({...data.items[0],id:9810,name:'Лютня',nameEn:'Lute',typeId:2,data:{}},
      {...data.items[0],id:9811,name:'Свеча',nameEn:'Candle',typeId:2,data:{}})
    Object.assign(data.items.find(i=>i.id===52).data,{
      tool_items:[{item_id:9810}],equipment_items:[{item_id:9811,count:3}],
      starting_coins:[{currency_id:2,amount:7},{currency_id:3,amount:8},{currency_id:4,amount:2}]
    })
  }
  if(process.argv.includes('--wizard-kit')){
    assert(process.argv.includes('--edition-2024'))
    data.items.find(i=>i.id===51).data.starting_kit={
      fixedPicks:[{id:'blade',label:'Клинок',count:1,options:['Кинжал','Учебный клинок']}]
    }
    data.items.push({...data.items[0],id:9806,name:'Кинжал',nameEn:'Dagger',typeId:1,data:{}})
  }
  if(!data.types.some(t=>t.id===1))data.types.push({id:1,name:'Оружие',countItems:1})
  data.items.push({...data.items[0],id:9805,name:'Учебный клинок',nameEn:'Practice blade',typeId:1,
    data:{available_in_starting_shop:true,cost:{value:2,suggest_id:3},weight:1}})
}

export async function wizardFlow(page,url,capture,requests,review=null) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const red=review?.red??process.argv.includes('--red-flow')
  const revised=process.argv.includes('--edition-2024')
  assert(!(red&&revised))
  const screen=async(w,h)=>{await page.setViewportSize({width:w,height:h});await page.waitForTimeout(500)}
  await screen(390,915)
  let redCatalogue
  if(red){
    const items=redCatalogue=redFixture()
    await page.route(url+'api/cyberpunk-red/catalogue',route=>route.fulfill({json:{items}}))
  }
  await page.goto(url+'#/chars/new'+(red?'?system=cyberpunk-red':''))
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2100)
  async function tap(x,y){await page.mouse.click(x,y,{delay:35});await page.waitForTimeout(540)}
  const next=()=>tap(331,880)
  const back=()=>tap(68,880)
  const prefix=red?'flow-red-':revised?'flow-2024-':'flow-dnd-'
  const shot=async label=>capture(prefix+label,400)
  const stage=async label=>{
    await shot(label)
    if(review||process.argv.includes('--wizard-layout')){
      for(const [w,h] of [[834,1100],[1440,980]]){
        await screen(w,h)
        await shot(label+'-'+w)
      }
      await screen(390,915)
    }
  }
  const savedKey='account:7:'+(red?'red-wizard:4':revised?'wizard:2':'wizard:1')
  const draft=async(key=savedKey)=>page.evaluate(k=>new Promise((resolve,reject)=>{
    const db=indexedDB.open('dndshare-compose')
    db.onerror=()=>reject(db.error)
    db.onsuccess=()=>{
      const tx=db.result.transaction('records','readonly')
      const row=tx.objectStore('records').get(k)
      tx.oncomplete=()=>{db.result.close();resolve(JSON.parse(row.result??'null'))}
      tx.onerror=()=>reject(tx.error)
    }
  }),key)
  const created=()=>requests.filter(createsCharacter).length
  assert.equal(created(),0)
  if(process.argv.includes('--red-recipes')){
    assert(red)
    const restore=async knownRecipes=>{
      await page.evaluate(({key,knownRecipes})=>new Promise((resolve,reject)=>{
        const db=indexedDB.open('dndshare-compose')
        db.onerror=()=>reject(db.error)
        db.onsuccess=()=>{
          const tx=db.result.transaction('records','readwrite')
          tx.objectStore('records').put(JSON.stringify({role:'medtech',step:0,name:'Медик',
            roleChoices:{surgery:1,pharmaceuticals:2,cryosystem:1,knownRecipes}}),key)
          tx.oncomplete=()=>{db.result.close();resolve()}
          tx.onerror=()=>reject(tx.error)
        }
      }),{key:savedKey,knownRecipes})
      await page.reload()
      await page.waitForSelector('canvas')
      await page.waitForTimeout(2100)
      await page.mouse.move(151,643)
      await page.mouse.wheel(0,600)
      await shot('recipe-gallery')
      await tap(142,530)
      await page.mouse.move(157,652)
      await page.mouse.wheel(0,1500)
      await shot('recipe-role')
    }
    await restore(['pharma-speedheal','pharma-retired'])
    const choices=async()=>(await draft()).roleChoices
    assert.deepEqual((await choices()).knownRecipes,['pharma-speedheal','pharma-retired'])
    await next()
    assert.equal((await draft()).step??0,0,'Stale recipe must block advancing')
    await shot('recipe-blocked')
    await tap(144,689)
    assert.deepEqual((await choices()).knownRecipes,['pharma-speedheal'])
    await tap(202,744)
    assert.deepEqual((await choices()).knownRecipes,['pharma-speedheal','pharma-rapid-detox'])
    await tap(257,565)
    await shot('recipe-reduced')
    assert.deepEqual(await choices(),{surgery:1,pharmaceuticals:1,cryosystem:1,knownRecipes:['pharma-speedheal']})
    const revealRecipes=async()=>{
      await page.mouse.move(157,652)
      await page.mouse.wheel(0,1500)
      await page.waitForTimeout(500)
    }
    await revealRecipes()
    await shot('recipe-list')
    await tap(88,745)
    assert.deepEqual((await choices()).knownRecipes,['pharma-speedheal'],'A full list must reject another selection')
    await tap(71,797)
    assert.deepEqual((await choices()).knownRecipes,[])
    await revealRecipes()
    await tap(88,745)
    assert.deepEqual((await choices()).knownRecipes,['pharma-antibiotic'])
    await revealRecipes()
    await shot('recipe-before-zero')
    await tap(258,516)
    await stage('recipe-empty')
    assert.deepEqual((await choices()).knownRecipes,[])
    assert.equal((await choices()).pharmaceuticals,0)
    await next()
    assert.equal((await draft()).step,1)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    assert.deepEqual((await choices()).knownRecipes,[])
    assert.equal((await choices()).pharmaceuticals,0)
    assert.equal((await draft()).name,'Медик')
    assert.equal(created(),0)
    return
  }
  if(revised){await tap(142,366);await page.waitForTimeout(1350)}
  await stage('start')
  if(red){
    await tap(135,340)
    await shot('confirm-role')
    await tap(285,519)
    await shot('selected')
    await next()
    await stage('life')
    await next()
    await stage('method')
    const edge=process.argv.includes('--red-edgerunner')
    await tap(115,edge?465:288)
    await shot('confirm-method')
    await tap(285,519)
    await next()
    await stage('stats')
    await tap(105,296)
    await stage('rolled')
    if(edge || process.argv.includes('--red-reroll')){
      const initial=await draft()
      assert.equal(initial.method,edge?'edgerunner':'streetrat')
      assert.equal(initial.rolls.length,edge?10:1)
      await tap(90,296)
      await shot('reroll')
      await tap(163,498)
      await waitForPrimaryAction(page,331,880)
      assert.deepEqual(await draft(),initial)
      await tap(90,296)
      await waitForCanvasLabel(page,{x:58,y:386,width:259,height:31})
      await tap(268,498)
      await waitForPrimaryAction(page,331,880)
      const rolled=await draft()
      assert.equal(rolled.rolls.length,initial.rolls.length)
      assert(rolled.rolls.every(n=>Number.isInteger(n)&&n>=1&&n<=10))
      await next()
      await stage('skills')
      assert.equal((await draft()).step,4)
      await back()
      assert.deepEqual(await draft(),rolled)
      if(edge){
        await tap(282,32)
        await shot('partial-rolled')
        const [response]=await Promise.all([page.waitForResponse(creationResponse,{timeout:8500}),tap(282,520)])
        assert.equal(response.status(),200)
        const {values}=response.request().postDataJSON().data
        assert.equal(values.creation.complete,false)
        assert.deepEqual(values.creation.statRolls,rolled.rolls)
        const {default:rules}=await import('../shared/content/rules/red.json',{with:{type:'json'}})
        const {tables}=rules.templates.find(t=>t.key===rolled.role)
        assert.deepEqual(values.stats,Object.fromEntries(rules.stats.map(({key},i)=>[key,tables[rolled.rolls[i]-1][key]])))
        assert.equal(created(),1)
        return
      }
    }
    await next()
    await stage('skills')
    await back()
    await shot('return-stats')
    await next()
    await next()
    await stage('shop')
    await next()
    await tap(112,250)
  }else{
    await next()
    await stage('origin')
    await tap(135,237)
    await shot('selected')
    await next()
    await stage('class')
    await tap(130,236)
    if(process.argv.includes('--wizard-kit')){
      await page.mouse.move(160,649)
      await page.mouse.wheel(0,565)
      await stage('kit')
      await tap(170,791)
      await shot('kit-menu')
      await tap(144,619)
      await page.keyboard.type('practice',{delay:50})
      await shot('kit-search')
      await tap(338,726)
      await shot('kit-inspect')
      const picked=async()=>(await draft()).equipmentChoices?.__fixed?.picks?.blade
      assert.equal(await picked(),undefined)
      await tap(338,885)
      await tap(170,791)
      await tap(127,673)
      await shot('kit-selected')
      assert.deepEqual(await picked(),[9806])
      await page.reload()
      await page.waitForSelector('canvas')
      await page.waitForTimeout(2000)
      // A fresh tab uses the account edition. Return to the separate 2024 draft.
      await tap(142,366)
      await page.waitForTimeout(1100)
      await stage('kit-reopened')
      assert.deepEqual(await picked(),[9806])
      await next()
      await shot('kit-next')
      assert.equal((await draft()).step,3)
      assert.equal(created(),0)
      return
    }
    await tap(322,671)
    await stage('equipment')
    await next()
    await stage('background')
    await tap(119,240)
    if(process.argv.includes('--wizard-background')){
      await page.mouse.move(165,613)
      await page.mouse.wheel(0,1250)
      await stage('background-grants')
    }
    await next()
    await stage('stats')
    await tap(88,234)
    await tap(53,174)
    if(revised){
      await tap(328,462)
      await tap(328,462)
      await tap(328,677)
      await shot('bonuses')
    }
    await next()
    await stage('shop')
    await tap(341,479)
    await shot('purchase')
    await back()
    await shot('return-stats')
    await next()
    await next()
    await tap(90,216)
  }
  const name=red?'Nova':'Elara'
  await page.keyboard.type(name,{delay:40})
  await stage('final')
  const saved=await draft()
  assert.equal(saved?.name,name)
  if(red){
    assert.equal(saved.role,'rockerboy')
    assert.equal(saved.method,'streetrat')
    assert.equal(saved.rolls.length,1)
  }else{
    assert.equal(Object.keys(saved.assignments).length,6)
    assert.equal(saved.buyEquipment,true)
    assert.equal(saved.cart.length,1)
    assert.equal(saved.cart[0].item_id,9805)
    assert.equal(saved.selected.background,52)
    if(revised){
      assert.equal(saved.backgroundAsi.STR,2)
      assert.equal(saved.backgroundAsi.DEX,1)
    }
  }
  await tap(207,881)
  await page.waitForURL(url+'#/chars/preview',{timeout:5500})
  await shot('preview')
  assert.equal(created(),0)
  await tap(31,35)
  await page.waitForTimeout(1000)
  assert.deepEqual(await draft(),saved)
  const interrupted=process.argv.includes('--wizard-interrupted')
  let first
  if(interrupted){
    await page.route('**/api/chars/creation/*',async route=>{
      const response=await route.fetch({postData:route.request().postDataBuffer()})
      first={url:route.request().url(),packet:route.request().postData(),uuid:(await response.json()).uuid}
      await route.abort('connectionreset')
    },{times:1})
    await next()
    for(let i=0;i<60&&!first;i++)await page.waitForTimeout(100)
    assert.ok(first?.uuid)
    await shot('lost')
    assert.deepEqual((await draft(savedKey+':creation')).body,JSON.parse(first.packet))
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2200)
    if(revised){await tap(142,366);await page.waitForTimeout(1350)}
    await shot('recover')
    assert.equal(created(),1,'The user must confirm a retry')
  }
  const response=page.waitForResponse(creationResponse,{timeout:8000})
  if(interrupted)await tap(275,560)
  else await next()
  const result=await response
  if(interrupted){
    assert.equal(result.url(),first.url)
    assert.ok(result.request().postData()===first.packet)
    assert.equal((await result.json()).uuid,first.uuid)
  }
  assert.ok(result.ok())
  const {uuid}=await result.json()
  await page.waitForURL(url+'#/char/'+uuid,{timeout:8500})
  await shot('created')
  const payload=result.request().postDataJSON()
  assert.equal(payload.templateId,red?3:1)
  assert.equal(payload.sourceVersionId,red?4:revised?2:1)
  const values=payload.data.values
  if(red){
    assert.equal(values.identity.handle,name)
    assert.equal(values.creation.complete,true)
    assert.equal(values.roles[0].key,saved.role)
    assert.deepEqual(values.creation.statRolls,saved.rolls)
    assert(values.inventory.entries.length>0)
  }else{
    assert.equal(values.name,name)
    assert.equal(values.race.id,50)
    assert.equal(values.classes[0].id,51)
    const rollup=process.argv.includes('--wizard-rollup')
    assert.equal(values.hp.current,rollup?(revised?13:11):10)
    if(rollup){
      assert.equal(values.hp.max.base,10)
      assert.deepEqual(values.hp.max.bonuses,[])
      assert.equal(values.hp.history[0].gain,10)
      assert.ok(values.abilities_race.some(row=>row.id===54))
      assert.equal(values.speed.base,30)
    }
    const inventory=[...(values.weapon||[]),...(values.items?.equipped||[]),...(values.items?.sections||[]).flatMap(s=>s.items)]
    assert.ok(inventory.some(i=>i.item_id===9805),'Purchase missing from the created sheet')
    if(process.argv.includes('--wizard-background')){
      assert(!inventory.some(i=>i.item_id===9810),'Tool proficiency became an owned item')
      assert.deepEqual(inventory.filter(i=>i.item_id===9811).map(i=>i.count),revised?[3]:[])
      assert.equal(values.money.amounts[2],revised?7:0)
      assert.equal(values.money.amounts[4],revised?2:0)
    }
    if(revised)assert(values.abilities_feats.some(item=>item.id===55))
  }
  assert.equal(await draft(),null)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture(prefix+'reopened',2300)
  assert.equal(created(),interrupted?2:1)
  assert.equal(await draft(savedKey+':creation'),null)
  assert.ok(!requests.includes('POST /chars'))
  const stored=await (await page.request.get(url+'api/char/'+uuid)).json()
  assert.deepEqual(stored.data.values,values)
  if(!review && process.env.DND_TEST_VUE_DIST){
    const {openWizardResultInVue}=await import('./wizard-result-vue.mjs')
    await openWizardResultInVue(page,url,uuid,stored,{redCatalogue,kind:red?'red':revised?'2024':'2014'})
  }
}
