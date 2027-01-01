import {createsCharacter,creationResponse} from './wizard-requests.mjs'
import assert from 'node:assert/strict'
import {waitForCanvasLabel,waitForPrimaryAction} from './canvas-actions.mjs'
import {redFixture} from './red-fixture.mjs'

import {checkDndCreation} from './wizard-fixture.mjs'
export {wizardFixture} from './wizard-fixture.mjs'

export async function wizardFlow(page,url,capture,requests,review=null) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const branches=process.argv.includes('--wizard-branches')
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
  if(process.argv.includes('--red-role-switch')){
    assert(red)
    const {redRoleSwitch}=await import('./red-build-review.mjs')
    await redRoleSwitch(page,tap,shot)
    assert.equal(created(),0)
    return
  }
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
    if(process.argv.includes('--wizard-heritage')){
      await shot('heritage-start')
      await page.mouse.move(160,649)
      await page.mouse.wheel(0,720)
      await shot('heritage-list')
      await tap(144,663)
      assert.equal((await draft()).raceVariant,'cold')
      await tap(130,318)
      const north=await draft()
      assert.equal(north.selected.subrace,9830)
      assert.equal(north.raceVariant,'')
      await page.mouse.wheel(0,464)
      await shot('heritage-north')
      await tap(129,359)
      await shot('heritage-rules')
      assert.deepEqual(await draft(),north)
      await tap(129,359)
      await tap(327,794)
      await shot('heritage-spell')
      await tap(338,885)
      assert.deepEqual(await draft(),north)
      await tap(121,256)
      assert.equal((await draft()).raceVariant,'cold')
      await stage('heritage-accepted')
    }
    await next()
    await stage('class')
    await tap(130,236)
    if(process.argv.includes('--wizard-training')){
      await page.mouse.move(160,649)
      await page.mouse.wheel(0,1550)
      await page.waitForTimeout(700)
      if(!revised){
        await page.mouse.wheel(0,-770)
        await page.waitForTimeout(600)
      }
      await shot('training-start')
      await tap(96,506)
      await shot('training-one')
      await tap(118,678)
      await tap(146,736)
      await shot('training-both')
      const trained=async()=> (await draft()).choices['9870|focus']?.slice().sort()
      assert.deepEqual(await trained(),['skill:1','tool:1'])
      await tap(328,502)
      await shot('training-breakdown')
      assert.deepEqual(await trained(),['skill:1','tool:1'])
      await tap(335,882)
      await tap(122,503)
      await shot('training-removed')
      assert.deepEqual(await trained(),['tool:1'])
      await tap(118,557)
      await tap(127,676)
      await shot('training-replaced')
      assert.deepEqual(await trained(),['skill:2','tool:1'])
      await page.mouse.wheel(0,revised?490:75)
      await page.waitForTimeout(700)
      await tap(321,798)
      assert.equal((await draft()).buyEquipment,true)
      await stage('training-ready')
    }else if(process.argv.includes('--wizard-magic')){
      await page.mouse.move(160,649)
      await page.mouse.wheel(0,1250)
      await page.waitForTimeout(700)
      // 2014 has the bard's additional kit choices below the shop switch.
      if(!revised){
        await page.mouse.wheel(0,-120)
        await page.waitForTimeout(600)
        await tap(329,405)
        assert.equal((await draft()).buyEquipment,true)
        await page.mouse.wheel(0,1250)
        await page.waitForTimeout(700)
      }
      await page.mouse.wheel(0,revised?-120:-212)
      await page.waitForTimeout(600)
      await shot('magic')
      await tap(129,258)
      await shot('magic-cantrip')
      assert.deepEqual((await draft()).choices.cantrips,['9840'])
      await tap(119,734)
      await shot('magic-limit')
      const selections=async()=> (await draft()).choices
      assert.deepEqual((await selections()).cantrips,['9840'])
      assert.deepEqual((await selections()).spells1,['9842'])
      await tap(115,615)
      assert.deepEqual((await selections()).spells1,['9842'])
      await tap(236,431)
      await shot('magic-schools')
      await tap(112,628)
      await shot('magic-filtered')
      await tap(116,revised?619:527)
      assert.deepEqual((await selections()).spells1,['9842','9841'])
      assert.deepEqual((await selections()).cantrips,['9840'])
      if(revised)await tap(324,796)
      await stage('magic-ready')
    }else if(branches){
      const selected=async()=> (await draft()).equipmentChoices?.loadout
      await page.mouse.move(160,649)
      await page.mouse.wheel(0,565)
      await stage('branches')
      // The tablet fits both columns. Returning to the phone resets its scroll offset.
      if(review || process.argv.includes('--wizard-layout')){
        await page.mouse.move(160,649)
        await page.mouse.wheel(0,565)
        await page.waitForTimeout(700)
      }
      assert.equal(await selected(),undefined)
      await tap(107,608)
      const money={optionId:'money'}
      assert.deepEqual(await selected(),money)
      await tap(262,788)
      await shot('branch-menu')
      assert.deepEqual(await selected(),money)
      await tap(349,719)
      await shot('branch-reader')
      assert.deepEqual(await selected(),money)
      await tap(337,883)
      await tap(262,788)
      await tap(123,718)
      const pair=blade=>({optionId:'pair',picks:{blade}})
      assert.deepEqual(await selected(),pair([null,9805]))
      await next()
      assert.equal((await draft()).step,2)
      await tap(267,730)
      await shot('branch-first')
      await tap(123,615)
      await shot('branch-both')
      assert.deepEqual(await selected(),pair([9806,9805]))
      await tap(90,686)
      assert.deepEqual(await selected(),pair([9806,9805]))
      assert.equal(created(),0)
    }else if(process.argv.includes('--wizard-kit')){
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
    }else await tap(322,671)
    await stage('equipment')
    await next()
    await stage('background')
    await tap(119,240)
    if(revised){
      await next()
      assert.equal((await draft()).step,3)
      await page.mouse.move(160,610)
      await page.mouse.wheel(0,480)
      await page.waitForTimeout(700)
      await shot('bonus-pick')
      if(process.argv.includes('--wizard-scores')){
        await tap(157,260)
        // The shorter one-group form fits nearer the bottom of the viewport.
        await tap(78,524)
        await tap(178,524)
        await tap(97,572)
        await shot('bonus-even')
        assert.deepEqual((await draft()).backgroundAsi,{STR:1,DEX:1,CON:1})
        await tap(64,392)
        assert.deepEqual((await draft()).backgroundAsi??{},{})
        await page.mouse.wheel(0,132)
        await page.waitForTimeout(600)
      }
      await tap(78,391)
      await tap(182,570)
      assert.deepEqual((await draft()).backgroundAsi,{STR:2,DEX:1})
    }
    if(process.argv.includes('--wizard-background')){
      await page.mouse.move(165,613)
      await page.mouse.wheel(0,1250)
      await stage('background-grants')
    }
    await next()
    await stage('stats')
    if(process.argv.includes('--wizard-scores')){
      await tap(151,172)
      await stage('points')
      await tap(230,172)
      await shot('dice')
      await tap(123,231)
      await page.waitForTimeout(800)
      await stage('rolled-stats')
      const rolls=(await draft()).rolls
      assert.equal(rolls.length,6)
      const totals=rolls.map(dice=>{
        assert.ok(dice.length===4 && dice.every(n=>Number.isInteger(n)&&n>=1&&n<=6))
        return dice.reduce((a,b)=>a+b,0)-Math.min(...dice)
      })
      assert.deepEqual(totals,totals.slice().sort((a,b)=>b-a))
      await tap(48,172)
      assert.deepEqual((await draft()).rolls,rolls)
    }
    await tap(88,234)
    await tap(53,174)
    if(revised){
      await shot('assigned')
      await tap(260,503)
      assert.equal((await draft()).backgroundAsi.STR,1)
      await tap(328,503)
      assert.equal((await draft()).backgroundAsi.STR,2)
      assert.equal((await draft()).backgroundAsi.DEX,1)
      await shot('bonuses')
    }
    await next()
    if(!branches){
      await stage('shop')
      await tap(341,479)
      await shot('purchase')
      await back()
      await shot('return-stats')
      await next()
      await next()
    }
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
    assert.equal(saved.buyEquipment,!branches)
    if(branches){
      assert.deepEqual(saved.equipmentChoices.loadout,{optionId:'pair',picks:{blade:[9806,9805]}})
      assert.deepEqual(saved.cart,[])
    }else{
      assert.equal(saved.cart.length,1)
      assert.equal(saved.cart[0].item_id,9805)
    }
    assert.equal(saved.selected.background,52)
    if(revised){
      assert.equal(saved.backgroundAsi.STR,2)
      assert.equal(saved.backgroundAsi.DEX,1)
    }
  }
  await tap(207,881)
  await page.waitForURL(url+'#/chars/preview',{timeout:5500})
  await shot('preview')
  assert.ok(!requests.some(r=>/^GET \/char\/preview(?:[/?]|$)/.test(r)),'Preview must use the wizard snapshot')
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
    checkDndCreation(values,name,revised)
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
