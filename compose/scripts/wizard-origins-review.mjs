import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {gunzipSync} from 'node:zlib'
import {waitForCanvasLabel} from './canvas-actions.mjs'
import {wizardArtwork} from './wizard-media-smoke.mjs'
import {wizardDraft} from './wizard-choices-smoke.mjs'
import {captureWizardStage} from './wizard-picks-review.mjs'

export function originFixtures(){
  const {editions,suggests}=JSON.parse(gunzipSync(readFileSync(new URL('../parity/wizard-v1.json.gz',import.meta.url))))
  return editions.map(({items,id,version,possessions})=>{
    const race=items.find(i=>i.typeId===8 && i.name===(version==='2014'?'Дварф':'Аасимар'))
    const subrace=version==='2014'?items.find(i=>i.id===race.data.subraces[0].id):null
    const charClass=items.find(i=>i.typeId===9 && i.name==='Жрец')
    const subclass=charClass.data.subclass_level===1?items.find(i=>i.id===charClass.data.subclasses[0].id):null
    const variant=race.data.variants?.[0]?.value??''
    assert.ok(race&&charClass&&(subrace||variant))
    assert.ok(items.every(i=>!i.userId))
    function configure(data){
      data.items=items
      data.sources[0].versions.find(v=>v.version===version).id=id
      Object.assign(data.context,{sourceVersionId:id,version})
      data.user.gameContext=data.context
      // The offline rule snapshot carries IDs but no glyphs. Both clients
      // must use the same text fallback, without calling a production asset host.
      data.reviewSuggests=Object.fromEntries(Object.entries(suggests).map(([id,rows])=>[
        id, rows.map(({svgId,iconImageId,...row})=>row),
      ]))
      data.contentSources=[...new Map(items.flatMap(i=>i.contentSources??[]).map(b=>[b.id,b])).values()]
      const names={1:'Оружие',2:'Снаряжение',4:'Способности класса',10:'Зелья',12:'Доспехи',
        13:'Транспорт',14:'Инструменты',16:'Подрасы',17:'Подклассы',18:'Умения',19:'Магические предметы'}
      for(const type of [1,2,4,10,12,13,14,16,17,18,19])
        data.types.push({id:type,name:names[type],fields:[],countItems:items.filter(i=>i.typeId===type).length})
      // The public row snapshot omits the item-type schema. Supply the reference
      // length field so both clients price measured goods in the same unit.
      data.types.find(t=>t.id===2).instanceFields=[{
        key:'length_ft',name:'Длина',type:'int',min:1,default:50,unit:'фт.',
        applies_when:{item_data_key:'measurement',value:'length'},
        unit_cost_data_key:'unit_cost_copper',unit_weight_data_key:'unit_weight',
      }]
    }
    const background=items.find(i=>i.typeId===11 && i.name==='Артист')
    const grant=possessions.find(c=>c.origin===background.id&&!c.takeGold)
    const owner=items.find(i=>i.id===grant.cls)
    assert.ok(owner && Object.keys(grant.selected).length)
    return {version,id,items,race,subrace,charClass,subclass,variant,configure,background,grant,owner}
  })
}

export async function reviewOrigins(page,origin,client,save,fixture,sizes,groups){
  const {version,id,items,race,subrace,charClass,subclass,variant}=fixture
  const cdp=await page.context().newCDPSession(page)
  const path=origin+(client?'/#/':'/')+'chars/new'
  await page.route(origin+'/api/items?*',route=>{
    const q=new URL(route.request().url()).searchParams
    const type=Number(q.get('typeId')), offset=Number(q.get('offset'))||0, limit=Number(q.get('limit'))||40
    return route.fulfill({json:{items:items.filter(i=>i.typeId===type).slice(offset,offset+limit)}})
  })
  await page.goto(path)
  if(client)await page.waitForSelector('canvas')
  await page.waitForTimeout(2400)
  const stages=[]
  if(groups.includes('wizard-persona'))stages.push([5,'identity','Личность'])
  if(groups.includes('wizard-origins'))stages.push([1,'origin','Происхождение'],[2,'class','Класс'])
  if(groups.includes('wizard-loadout'))stages.push([2,'equipment','Начальный комплект'],[3,'background','Предыстория'])
  if(groups.includes('wizard-scores-shop'))stages.push([4,'stats','Характеристики'],[6,'shop','Магазин'])
  for(const [step,key,label] of stages){
    const loadout=key==='equipment'||key==='background'
    const {background,grant,owner}=fixture
    const picked={race,subrace,...(step>=3||loadout?{charClass:owner}:step===2?{charClass,subclass}:{}),
      ...(step>=3?{background}:{})}
    const selected=Object.fromEntries(Object.entries(picked).filter(([,v])=>v).map(([k,v])=>[k,v.id]))
    const draft={version,step,name:'Мира',raceVariant:variant}
    const choices=step>=3?Object.fromEntries(Object.entries(grant.selected).map(([k,v])=>['background:'+k,[String(v)]])):{}
    const shop=key==='shop'
    const identity=step===5
    const media=identity?await wizardArtwork(page,origin+'/'):null
    const persona={alignment:'Законно-добрый',appearance:'<p>Шрам над левой бровью.</p>',age:'35',height:'165 см',
      weight:'65 кг',eyes:'Карие',hair:'Чёрные',skin:'Смуглая',traits:'<p>Говорит <strong>тихо</strong>.</p>',
      ideals:'<p>Справедливость</p>',bonds:'<p>Семья</p>',flaws:'<p>Упрямство</p>',
      backstory:'<p>Выросла у моря.</p>',allies:'<p>Местные рыбаки.</p>'}
    const weapon=items.find(i=>i.typeId===1&&i.name==='Алебарда')
    const wealth={classKey:version==='2014'?'barbarian':'bard',gold:version==='2014'?50:90,rolls:[],multiplier:10}
    const cart=[{item_id:weapon.id,count:1,params:{}}]
    const scores={STR:15,DEX:14,CON:13,INT:12,WIS:10,CHA:8}
    const assignments=Object.fromEntries(Object.keys(scores).map((stat,i)=>[stat,i]))
    if(version==='2024'&&step>=4)draft.backgroundAsi={STR:2,DEX:1}
    if(client)await wizardDraft(page,{...draft,editionId:id,selected,choices,...(step>=4?{assignments}:{}),
      ...(identity?{persona,portraitUpload:media.portrait,iconUploadId:media.icon.upload_id,
        template:'DND5',backgroundAsi:draft.backgroundAsi??{},buyEquipment:false,cart:[],wealth:null,
        contentSources:{mode:'all',ids:[],allowLegacy:false},media:{},method:'array',rolls:[],scores:{}}:{}),
      ...(shop?{buyEquipment:true,wealth,cart}:loadout||identity?{equipmentChoices:grant.kit}:{})})
    else await page.evaluate(d=>localStorage.setItem('dnd-create-wizard-v2',JSON.stringify(d)),{
      ...draft,flowVersion:4,...picked,step:shop?5:step,...(step>=4?{scores}:{}),
      ...(identity?{persona:{...persona,...media},classEquipmentChoices:grant.kit}:{}),
      ...(shop?{buyStartingEquipment:true,startingWealthRoll:wealth,startingShopCart:[{...weapon,...cart[0]}]}:
        loadout?{classEquipmentChoices:grant.kit}:{}),
      ...(step>=3?{backgroundItemChoices:grant.selected}:{}),
      ...(step===3&&version==='2024'?{backgroundAsi:{STR:2,DEX:1}}:{})})
    const start=performance.now()
    await page.reload()
    if(client){
      await page.waitForSelector('canvas')
      // The title below the selected art, outside the navigation and the progress bar.
      if(step>=4)await waitForCanvasLabel(page,{x:20,y:145,width:320,height:140},80)
      else await waitForCanvasLabel(page,{x:27,y:step===3?454:389,width:198,height:38},55)
    }else{
      const target = identity ? page.getByPlaceholder('Как зовут героя?') : shop ? page.getByText(/Начальное богатство/) : step===4 ? page.getByText('Быстрая сборка',{exact:true})
        : page.getByText(step===1?race.name:step===3?background.name:picked.charClass.name,{exact:true})
      await target.filter({visible:true}).first().waitFor({timeout:8000})
    }
    const readyMs=Math.round(performance.now()-start)
    await page.waitForTimeout(1200)
    const heap=await cdp.send('Runtime.getHeapUsage')
    console.log(JSON.stringify({profile:key,version,client:client?'compose':'vue',rows:items.length,readyMs,
      jsHeapMiB:Math.round(heap.usedSize/1048576),backingStoreMiB:Math.round(heap.backingStorageSize/1048576)}))
    if(client){
      const restored=await wizardDraft(page,null,id)
      assert.deepEqual(restored.selected,selected)
      assert.equal(restored.step,step)
      if(step>=4)assert.deepEqual(restored.assignments,assignments)
      if(shop){
        assert.equal(restored.wealth.gold,wealth.gold)
        assert.deepEqual(restored.cart,cart)
      }
      for(const [k,v] of Object.entries(choices))assert.deepEqual(restored.choices[k],v,k)
    }
    if(client && step===3 && version==='2024'){
      await page.mouse.move(160,700)
      await page.mouse.wheel(0,480)
      await page.waitForTimeout(700)
      await page.screenshot({path:"build/bonus-preview.png"})
      await page.mouse.click(75,361)
      await page.waitForTimeout(500)
      await page.mouse.click(164,453)
      await page.waitForTimeout(650)
      assert.deepEqual((await wizardDraft(page,null,id)).backgroundAsi,{STR:2,DEX:1})
      // A kit and a proficiency depend on the same origin choice. Taking
      // gold should only drop the equipment, not reset the proficiency.
      for(const [x,mode] of [[145,'yes'],[60,'no']]){
        await page.mouse.click(x,647,{delay:60})
        const deadline=Date.now()+6500
        let draft
        do{
          await page.waitForTimeout(180)
          draft=await wizardDraft(page,null,id)
        }while(draft?.choices?.backgroundGold?.[0]!==mode&&Date.now()<deadline)
        assert.deepEqual(draft.choices.backgroundGold,[mode])
        for(const [k,v] of Object.entries(choices))assert.deepEqual(draft.choices[k],v,k)
      }
    }
    if(step===3&&version==='2024'){
      if(!client)await page.getByText('Прибавки к характеристикам',{exact:true}).first().scrollIntoViewIfNeeded({timeout:4000})
      await captureWizardStage(page,save,sizes,'profile-bonuses-2024','Прибавки предыстории · 2024')
    }
    if(loadout){
      if(client){
        await page.mouse.move(160,700)
        await page.mouse.wheel(0,6000)
      }else if(step===3){
        await page.getByText('Барабаны',{exact:true}).filter({visible:true}).last().scrollIntoViewIfNeeded({timeout:4000})
      }else{
        await page.getByText('Стартовое снаряжение',{exact:true}).first().scrollIntoViewIfNeeded({timeout:4000})
      }
      await page.waitForTimeout(600)
    }
    await captureWizardStage(page,save,sizes,'profile-'+key+'-'+version,label+' · '+version)
    if(identity){
      const before=client?await wizardDraft(page,null,id):null
      if(client){
        assert.deepEqual(before.persona,persona)
        assert.equal(before.iconUploadId,media.icon.upload_id)
        assert.equal(before.portraitUpload.upload_id,media.portrait.upload_id)
        await page.mouse.click(203,881)
        await page.waitForURL(origin+'/#/chars/preview',{timeout:8000})
      }else{
        await page.getByRole('button',{name:'Предпросмотр листа',exact:true}).click({timeout:6000})
        await page.getByText('Мира',{exact:true}).filter({visible:true}).first().waitFor({timeout:7000})
      }
      await page.mouse.move(2,2)
      await page.waitForTimeout(1200)
      await captureWizardStage(page,save,sizes,'profile-preview-'+version,'Предпросмотр · '+version)
      if(client){
        await page.mouse.click(28,38)
        await page.waitForURL(path,{timeout:8000})
        await page.waitForTimeout(1200)
        assert.deepEqual(await wizardDraft(page,null,id),before)
        await page.reload()
        await page.waitForSelector('canvas')
        await waitForCanvasLabel(page,{x:20,y:145,width:320,height:140},80)
        assert.deepEqual(await wizardDraft(page,null,id),before)
      }
    }
  }
  await cdp.detach()
}
