import {createsCharacter,creationResponse} from './wizard-requests.mjs'
import assert from 'node:assert/strict'

// Use the same entry points as a restored, unsaved character. No authenticated server.
export function choiceFixture(data) {
  const item=id=>data.items.find(row=>row.id===id)
  data.types.push({id:2,name:'Снаряжение',countItems:2})
  const goods={...item(55),typeId:2,id:805,name:'Стрелы',data:{
    cost:{value:3,suggest_id:3},available_in_starting_shop:true,purchase_quantity:5,
    description:'В одной упаковке пять стрел.',
  }}
  data.items.push(goods,{...goods,id:806,name:'Тент',data:{...goods.data,cost:{value:200,suggest_id:3}}})
  item(50).data={feat_choice:{count:1}}
  item(51).data={spellcasting:{start_level:1,ability:6,cantrips_known:1,spells_known:1}}
  item(52).data={feature:'Попутчики',feature_desc:'<p>Вы знаете <b>дорогу</b>.</p>'}
  item(55).name='Атлет'
  item(55).data={choices:[{key:'ability',text:'Выберите характеристику',count:1,source:'inline',
    options:[{label:'Сила',value:1},{label:'Ловкость',value:2}],ability_bonus:1}]}
  if(process.argv.includes('--wizard-grant'))item(55).data.choices.push({
    key:'gift',text:'Заговор',count:1,source:'item',from_item_type_id:5,
    item_filter:{lvl:0},grant_spells:true,casting_ability:4,slotless:true,
  })
  item(53).data={description:'Проверка заклинания',lvl:0,classes:[51],time:{kind:'action'},range:{kind:'touch'}}
  data.items.push({...item(53),id:1054,name:'Щит',data:{...item(53).data,lvl:1}})
  data.items.push({...item(53),id:1053,name:'Свет',data:{...item(53).data,range:{kind:'self'}}})
  if(process.argv.includes('--wizard-live')){
    data.handbookScenario=handbookScenario(data)
    data.types.push({id:201,name:'Спутники',countItems:1})
    item(55).data.choices.push({key:'companion',text:'Спутник',count:1,source:'item',from_item_type_id:201})
    data.items.push({...item(55),typeId:201,id:1201,name:'Ворон',userId:7,
      contentSources:[{id:99,name:'Вне списка'}],data:{}})
  }
  if(process.argv.includes('--wizard-books')){
    const supplement={id:2,code:'ADD',name:'Дополнение'}
    item(50).contentSources=[...item(50).contentSources,supplement]
    item(51).data.subclass_level=1
    item(51).data.subclasses=[904]
    data.items.push({...item(51),id:904,typeId:17,name:'Школа теней',data:{class:51}})
    for(const id of [904,1053,1054,806])item(id).contentSources=[supplement]
    item(1053).userId=7
    data.types.push({id:17,name:'Подкласс',countItems:1})
  }
}

// The same two pages and explicit release point drive Chromium and Android.
function handbookScenario(data) {
  let release,pending=false
  const gate=new Promise(resolve=>{release=resolve})
  return async (url,req,reply)=>{
    if(url.pathname==='/api/test/wizard-release' && req.method==='POST'){
      release()
      reply({pending})
      return true
    }
    const query=url.searchParams
    if(url.pathname!=='/api/handbook/sync'||query.get('sourceId')!=='1'||!query.has('cursor'))return false
    const base={protocol:1,full:false,serverTime:'2026-01-02'}
    const removed=[1201,1054]
    const cursor=query.get('cursor')
    if(cursor==='head'){
      reply({...base,hasMore:true,nextCursor:'pending',
        entries:removed.map(id=>({id,revision:2,changedAt:base.serverTime,deleted:true}))})
      return true
    }
    if(cursor!=='pending' && cursor!=='complete')return false
    pending=true
    await gate
    const old=data.items.find(row=>row.id===1201)
    const added=[{...old,id:1202,name:'Лис'},{...old,id:1203,name:'Скрытый',hidden:true},
      {...old,id:1204,name:'Из дополнения',userId:null}]
    reply({...base,hasMore:false,cursor:'complete',
      entries:cursor==='complete'?[]:added.map(item=>({item,id:item.id,changedAt:base.serverTime,revision:1,deleted:false})),
      visibleIds:data.items.map(item=>item.id).filter(id=>!removed.includes(id)).concat(added.map(item=>item.id))})
    return true
  }
}

export async function wizardDraft(page,draft=null,edition=draft?.editionId??1) {
  return wizardRecord(page,'account:7:wizard:'+edition,draft)
}

export async function wizardRecord(page,key,draft=null) {
  return page.evaluate(({draft,key})=>new Promise((resolve,reject)=>{
    const db=indexedDB.open('dndshare-compose',1)
    db.onerror=()=>reject(db.error)
    db.onsuccess=()=>{
      const tx=db.result.transaction('records',draft?'readwrite':'readonly')
      const store=tx.objectStore('records')
      const op=draft?store.put(JSON.stringify(draft),key):store.get(key)
      tx.oncomplete=()=>{db.result.close();resolve(draft||JSON.parse(op.result||'null'))}
      tx.onerror=()=>reject(tx.error)
    }
  }),{draft,key})
}

export async function choiceSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.waitForTimeout(1400)
  assert.equal(page.url(),url+'#/chars/new')
  const localDraft=draft=>wizardDraft(page,draft)
  async function restore(step,extra={}) {
    await localDraft({version:'2014',editionId:1,step,name:'Тест',selected:{race:50,charClass:51},...extra})
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2600)
    assert.equal(page.url(),url+'#/chars/new')
  }
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(650)
  }
  if(process.argv.includes('--wizard-live')){
    const seed={name:'Мира',contentSources:{mode:'selected',ids:[1],allowLegacy:false},
      choices:{cantrips:['53'],spells1:['1054'],feats:['55'],'55|ability':['1'],'55|companion':['1201']}}
    await page.evaluate(()=>new Promise((resolve,reject)=>{
      const db=indexedDB.open('dndshare-compose',1)
      db.onerror=()=>reject(db.error)
      db.onsuccess=()=>{
        const tx=db.result.transaction('records','readwrite')
        const store=tx.objectStore('records'),key='account:7:library:1'
        const op=store.get(key)
        op.onsuccess=()=>{
          const snapshot=JSON.parse(op.result||'null')
          if(snapshot?.cursor!=='head')return tx.abort()
          store.put(JSON.stringify({...snapshot,checkedAt:0}),key)
        }
        tx.oncomplete=()=>{db.result.close();resolve()}
        tx.onabort=()=>reject(new Error('Missing initial handbook snapshot'))
      }
    }))
    if(process.argv.includes('--wizard-submit-refresh')){
      await restore(1,seed)
      let release,created
      const gate=new Promise(resolve=>{release=resolve})
      await page.route('**/api/chars/creation/*',async route=>{
        if(route.request().method()!=='PUT')return route.continue()
        const response=await route.fetch()
        created=await response.json()
        await gate
        await route.fulfill({response})
      })
      let refreshed
      try{
        await tap(286,35)
        await capture('wizard-submit-confirm')
        await tap(286,508)
        for(let i=0;i<60&&!created;i++)await page.waitForTimeout(100)
        assert.ok(created?.uuid)
        const result=await page.request.post(url+'api/test/wizard-release')
        assert.ok((await result.json()).pending)
        for(let i=0;i<60&&(await localDraft()).choices.spells1?.length;i++)await page.waitForTimeout(100)
        refreshed=await localDraft()
        assert.deepEqual(refreshed.choices.spells1||[],[])
        assert.deepEqual(refreshed.choices['55|companion']||[],[])
        assert.deepEqual(refreshed.choices.cantrips,['53'])
        await capture('wizard-submit-refreshed')
      }finally{release()}
      await page.waitForURL(url+'#/char/'+created.uuid,{timeout:8000})
      assert.deepEqual(await localDraft(),refreshed,'A late success must not erase a newer draft')
      assert.equal(requests.filter(createsCharacter).length,1)
      return
    }
    try{
      await restore(1,seed)
      await capture('wizard-live-before')
      assert.deepEqual((await localDraft()).choices,seed.choices)
      await tap(150,644)
      await tap(92,678)
      await capture('wizard-live-edit')
    }finally{
      const response=await page.request.post(url+'api/test/wizard-release')
      assert.ok((await response.json()).pending)
    }
    for(let i=0;i<60 && (await localDraft()).choices.spells1?.length;i++)await page.waitForTimeout(100)
    await capture('wizard-live-new',500)
    const refreshed=await localDraft()
    assert.equal(refreshed.name,seed.name)
    assert.deepEqual(refreshed.choices.spells1||[],[])
    assert.deepEqual(refreshed.choices['55|companion']||[],[])
    assert.deepEqual(refreshed.choices['55|ability'],['1'])
    assert.deepEqual(refreshed.choices.cantrips,['53'])
    await tap(90,798)
    await tap(318,881)
    const saved=await localDraft()
    assert.deepEqual(saved.choices['55|companion'],['1202'])
    assert.deepEqual(saved.choices['55|ability'],['2'])
    assert.deepEqual(saved.choices.spells1||[],[])
    assert.deepEqual(saved.choices.cantrips,['53'])
    await page.route('**/api/**',route=>route.abort('internetdisconnected'))
    await page.reload()
    await page.waitForSelector('canvas')
    await capture('wizard-live-offline',2200)
    assert.deepEqual((await localDraft()).choices,saved.choices)
    await page.unroute('**/api/**')
    assert.ok(!requests.some(createsCharacter))
    return
  }
  if(process.argv.includes('--wizard-books')){
    const seed={name:'Мира',selected:{race:50,charClass:51,subclass:904,background:52},
      choices:{cantrips:['1053'],spells1:['1054'],feats:['55'],'55|ability':['2']},
      cart:[{item_id:805,count:5,params:{}},{item_id:806,count:1,params:{}}],
      buyEquipment:true,wealth:{classKey:'bard',gold:325,rolls:[],multiplier:10}}
    await restore(0,seed)
    await tap(300,606)
    await tap(336,763)
    await tap(336,678)
    await tap(318,881)
    await page.waitForTimeout(700)
    const empty=await localDraft()
    assert.deepEqual(empty.contentSources,{mode:'selected',ids:[],allowLegacy:true})
    assert.equal(empty.selected?.race,undefined)
    await restore(0,seed)
    await capture('wizard-books-before')
    await tap(300,606)
    await capture('wizard-books-dialog')
    const before=await localDraft()
    assert.deepEqual(before.selected,seed.selected)
    await tap(336,678)
    await capture('wizard-books-empty')
    await tap(65,534)
    await capture('wizard-books-impact')
    assert.deepEqual(await localDraft(),before)
    await tap(233,883)
    assert.deepEqual(await localDraft(),before,'Cancelling must not consume any selection')
    await tap(300,606)
    await tap(336,678)
    await tap(65,534)
    await tap(318,881)
    await capture('wizard-books-notice',1050)
    const saved=await localDraft()
    function verify(snapshot){
      assert.deepEqual(snapshot.contentSources.ids,[1])
      assert.equal(snapshot.contentSources.mode,'selected')
      assert.equal(snapshot.name,seed.name)
      assert.deepEqual(snapshot.selected,{race:50,charClass:51,background:52})
      assert.deepEqual(snapshot.choices.cantrips,['1053'])
      assert.deepEqual(snapshot.choices.spells1||[],[])
      assert.deepEqual(snapshot.choices.feats,['55'])
      assert.deepEqual(snapshot.choices['55|ability'],['2'])
      assert.deepEqual(snapshot.cart,[seed.cart[0]])
      assert.deepEqual(snapshot.wealth,seed.wealth)
      assert.equal(snapshot.buyEquipment,true)
    }
    verify(saved)
    await page.reload()
    await page.waitForSelector('canvas')
    await capture('wizard-books-reopened',2200)
    verify(await localDraft())
    // A previous client may already have saved the filter with obsolete child choices.
    await restore(0,{...seed,contentSources:saved.contentSources})
    verify(await localDraft())
    await capture('wizard-books-recovered')
    const disconnected=[]
    await page.route('**/api/**',route=>{
      disconnected.push(new URL(route.request().url()).pathname)
      return route.abort('internetdisconnected')
    })
    await restore(0,{...seed,contentSources:saved.contentSources})
    verify(await localDraft())
    await capture('wizard-books-offline')
    assert.ok(disconnected.includes('/api/user/checkAuth'))
    assert.ok(!disconnected.some(path=>path.startsWith('/api/items/')))
    await page.unroute('**/api/**')
    assert.ok(!requests.some(createsCharacter))
    return
  }
  if(process.argv.includes('--wizard-two-tabs')){
    await restore(1)
    const other=await page.context().newPage()
    try{
      await other.setViewportSize(page.viewportSize())
      await other.goto(url+'#/chars/new')
      await other.waitForSelector('canvas')
      await other.waitForTimeout(2400)
      for(const [x,y] of [[126,505],[90,795],[325,881]]){
        await other.mouse.click(x,y)
        await other.waitForTimeout(700)
      }
      const latest=await localDraft()
      assert.deepEqual(latest.choices['55|ability'],['2'])
      await page.bringToFront()
      await tap(126,505)
      await tap(82,741)
      await tap(325,881)
      await capture('wizard-two-tabs-conflict')
      assert.deepEqual(await localDraft(),latest)
      await tap(186,529)
      await capture('wizard-two-tabs-blocked')
      assert.deepEqual(await localDraft(),latest)
      const before=await page.evaluate(()=>performance.timeOrigin)
      await tap(285,880)
      await tap(280,529)
      await capture('wizard-two-tabs-recovered',1200)
      assert.equal(await page.evaluate(()=>performance.timeOrigin),before)
      assert.deepEqual(await localDraft(),latest)
      await tap(150,644)
      await tap(82,741)
      await tap(325,881)
      assert.deepEqual((await localDraft()).choices['55|ability'],['1'])
      assert.ok(!requests.some(createsCharacter))
    }finally{await other.close()}
    return
  }
  const grant=process.argv.includes('--wizard-grant')
  if(!grant)await checkControls()
  async function checkControls(){
    await restore(1)
    await capture('wizard-feats')
    await tap(126,505)
    await capture('wizard-feat-config')
    await tap(82,741)
    assert.deepEqual((await localDraft()).choices||{},{})
    await tap(227,881)
    assert.deepEqual((await localDraft()).choices||{},{})
    await tap(126,505)
    await tap(90,795)
    await tap(325,881)
    const saved=await localDraft()
    assert.deepEqual(saved.choices.feats,['55'])
    assert.deepEqual(saved.choices['55|ability'],['2'])
    await capture('wizard-feat-saved')
    await tap(150,644)
    await tap(82,741)
    await tap(227,881)
    assert.deepEqual((await localDraft()).choices['55|ability'],['2'])
    await restore(2)
    await capture('wizard-spells')
    await tap(115,517)
    assert.deepEqual((await localDraft()).choices.cantrips,['53'])
    await tap(110,592)
    assert.deepEqual((await localDraft()).choices.cantrips,['53'])
    await tap(327,592)
    await capture('wizard-spell-details')
    await page.keyboard.press('Escape')
    await page.waitForTimeout(500)
    assert.deepEqual((await localDraft()).choices.cantrips,['53'])
    await restore(6,{buyEquipment:true,wealth:{classKey:'bard',gold:125,rolls:[],multiplier:10}})
    await capture('wizard-products')
    await tap(341,550)
    assert.deepEqual((await localDraft()).cart||[],[])
    await tap(341,481)
    assert.equal((await localDraft()).cart[0]?.count,5)
    await tap(190,881)
    await tap(342,755)
    assert.equal((await localDraft()).cart[0]?.count,10)
    await capture('wizard-basket')
    await tap(315,881)
    await tap(203,216)
    await tap(165,495)
    assert.equal((await localDraft()).cart[0]?.count,10)
    await tap(203,216)
    await tap(264,495)
    const rolled=await localDraft()
    assert.equal(rolled.wealth.rolls.length,5)
    assert.equal(rolled.wealth.gold,rolled.wealth.rolls.reduce((sum,n)=>sum+n,0)*10)
    assert.deepEqual(rolled.cart||[],[])
    await capture('wizard-rerolled')
    await restore(5)
    await tap(259,275)
    await capture('wizard-alignment')
    await tap(84,358)
    assert.equal((await localDraft()).persona.alignment,'Законно-добрый')
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2600)
    await tap(259,275)
    await page.keyboard.press('Escape')
    await page.waitForTimeout(550)
    assert.equal((await localDraft()).persona.alignment,'Законно-добрый')
    assert.ok(!requests.some(createsCharacter))
  }
  // Walk a valid restored draft through every step, then verify the HTTP document and reopened sheet.
  const identity={alignment:'Законно-добрый',appearance:'<p>Шрам</p>',age:'35',height:'160 см',weight:'59 кг',
    hair:'Рыжие',eyes:'Карие',skin:'Светлая',traits:'<p>Тихо <strong>говорит</strong>.</p>',
    ideals:'<p>Свобода</p>',bonds:'<p>Семья</p>',flaws:'<p>Спешит</p>',
    backstory:'<p>Родилась в порту.</p>',allies:'<p>Команда</p>'}
  await restore(0,{
    name:'Астра',selected:{race:50,charClass:51,background:52},
    assignments:{STR:0,DEX:1,CON:2,INT:3,WIS:4,CHA:5},
    choices:{feats:['55'],'55|ability':['2'],...(grant?{'55|gift':['53']}:{}),cantrips:['53'],spells1:['1054']},
    buyEquipment:true,wealth:{classKey:'bard',gold:125,rolls:[],multiplier:10},
    cart:[{item_id:805,count:10,params:{}}],
    persona:{...identity,notes:'<p>Запись</p>'}
  })
  for(const step of [1,2,3,4,6,5]) {
    await tap(335,881)
    let current=await localDraft()
    for(let n=0;n<25 && current?.step!==step;n++){
      await page.waitForTimeout(100)
      current=await localDraft()
    }
    if(current?.step!==step) await capture('wizard-choice-stalled-'+step,0)
    assert.equal(current?.step,step,'Navigation to wizard step '+step)
  }
  await tap(214,881)
  await page.waitForURL(url+'#/chars/preview',{timeout:6000})
  assert.ok(!requests.some(createsCharacter))
  await tap(24,38)
  await page.waitForURL(url+'#/chars/new',{timeout:6000})
  await page.waitForTimeout(1200)
  const savedResponse=page.waitForResponse(creationResponse,{timeout:8000})
  await tap(329,881)
  const response=await savedResponse
  assert.ok(response.ok())
  const {uuid}=await response.json()
  await page.waitForURL(url+'#/char/'+uuid,{timeout:6000})
  const restored=await (await page.request.get(url+'api/char/'+uuid)).json()
  assert.deepEqual(restored.data,response.request().postDataJSON().data)
  const {values}=restored.data
  assert.equal(values.name,'Астра')
  for(const [key,text] of Object.entries(identity))assert.equal(values['person_'+key],text,key)
  assert.equal(values.person_alignment,'Законно-добрый')
  assert.equal(values.person_appearance,'<p>Шрам</p>')
  assert.equal(values.notes,'Умение предыстории — Попутчики: Вы знаете дорогу.\n\n<p>Запись</p>')
  assert.deepEqual(values.abilities_feats[0].choices.ability,[2])
  assert.deepEqual(values.spells.tabs[0].spells.map(sp=>sp.id),[53,1054])
  if(grant){
    assert.equal(values.spells.grants.length,1)
    const [gift]=values.spells.grants
    assert.deepEqual([gift.id,gift.source.item_id,gift.casting_ability,gift.slotless],[53,55,4,true])
    assert.equal(values.DEX.value.bonuses.find(row=>row.sourceFeatKey==='feat:55').value,1)
  }
  assert.equal(values.money.amounts['3'],119)
  assert.equal(values.items.sections[0].items.find(entry=>entry.item_id===805).count,10)
  assert.equal(requests.filter(createsCharacter).length,1)
  await capture(grant?'wizard-grant-created':'wizard-created')
  assert.equal(await localDraft(),null,'Successful creation must clear the saved draft')
  if(grant && process.env.DND_TEST_VUE_DIST){
    const {openWizardResultInVue}=await import('./wizard-result-vue.mjs')
    await openWizardResultInVue(page,url,uuid,restored)
  }

}
