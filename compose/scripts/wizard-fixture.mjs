import assert from 'node:assert/strict'

export function wizardFixture(data,flags=process.argv){
  if(flags.includes('--wizard-rollup')){
    Object.assign(data.items.find(i=>i.id===54).data,{
      race_ids:[50],hp_bonuses:[{per_level:1},{base:25,level:2}],
      defenses:[{kind:'resistance',damage_type:5}],
      derived_effects:[{kind:'speed_bonus',value:5}],
    })
    data.items.find(i=>i.id===50).data.speed=30
    data.items.find(i=>i.id===55).data.hp_bonuses=[{per_level:2}]
  }
  if(flags.includes('--edition-2024')){
    for(const item of data.items)item.compatibility=[{sourceVersionId:2,status:'native'}]
    data.items.find(i=>i.id===52).data.origin_feat_id=55
    data.items.find(i=>i.id===55).data.category='origin'
  }
  if(flags.includes('--wizard-background')){
    if(!data.types.some(t=>t.id===2))data.types.push({id:2,name:'Снаряжение',countItems:2})
    data.items.push({...data.items[0],id:9810,name:'Лютня',nameEn:'Lute',typeId:2,data:{}},
      {...data.items[0],id:9811,name:'Свеча',nameEn:'Candle',typeId:2,data:{}})
    Object.assign(data.items.find(i=>i.id===52).data,{
      tool_items:[{item_id:9810}],equipment_items:[{item_id:9811,count:3}],
      starting_coins:[{currency_id:2,amount:7},{currency_id:3,amount:8},{currency_id:4,amount:2}]
    })
  }
  if(flags.includes('--wizard-training')){
    const owner=data.items.find(i=>i.id===51)
    Object.assign(owner.data,{skill_choice:{count:1,from:[1,2]},tool_prof:[1]})
    data.reviewSuggests={...data.reviewSuggests,
      15:[{id:1,typeId:15,value:'Атлетика'},{id:2,typeId:15,value:'Акробатика'}],
      5:[{id:1,typeId:5,value:'Воровские инструменты'},{id:2,typeId:5,value:'Набор травника'}]}
    data.items.push({...owner,id:9870,typeId:4,name:'Компетентность',nameEn:'Expertise',data:{
      class_ids:[{id:51}],level:1,choices:[{key:'focus',text:'Выберите два владения',source:'suggest_union',
        count:2,requires_proficiency:true,exclude_rank:2,suggest_sources:[
          {prefix:'skill',suggest_id:15},{prefix:'tool',suggest_id:5}]}],
      derived_effects:['skill','tool'].map(prefix=>({kind:prefix+'_proficiency',choice_key:'focus',
        rank:2,target_from_choice:true,choice_value_prefix:prefix})),
    }})
  }
  if(flags.includes('--wizard-magic')){
    const owner=data.items.find(i=>i.id===51)
    Object.assign(owner.data,{caster_progression:'full',
      spellcasting:{ability:6,selection_mode:'spellbook',prepares:true,
        known_progression:[{level:1,cantrips:1,spells:2}],allowed_schools:[1],
        unrestricted_progression:[{level:1,count:1}]},
      granted_spells:[{level:1,spell:9844},{level:3,spell:9845}]})
    data.reviewSuggests={...data.reviewSuggests,7:[{id:1,typeId:7,value:'Иллюзия'},{id:2,typeId:7,value:'Воплощение'}]}
    for(const [id,name,lvl,schoolId] of [[9840,'Искра',0,2],[9841,'Зеркало',1,1],
      [9842,'Луч',1,2],[9843,'Волна',1,2],[9844,'Доменный дар',1,1],[9845,'Поздний дар',2,1]]){
      data.items.push({...owner,id,typeId:5,name,nameEn:'Spell '+id,data:{
        lvl,schoolId,classes:id<9844?[{id:51}]:[],desc:'Описание заклинания '+name}})
    }
  }
  if(flags.includes('--wizard-heritage')){
    data.types.push({id:16,name:'Разновидности',countItems:2})
    const race=data.items.find(i=>i.id===50)
    Object.assign(race.data,{subraces:[9830,9831],variants:[{value:'cold',label:'Родительский вариант',speed:20}]})
    const add=(id,name,typeId,fields)=>data.items.push({...race,id,name,nameEn:'Origin '+id,typeId,data:fields})
    add(9830,'Северный род',16,{race:50,variants:[
      {value:'cold',label:'Северное сияние',damage_type:5,defenses:[{kind:'resistance',damage_type:5}],
        size_description:'Рост от 150 до 180 см',benefits:[{text:'Сопротивление холоду'}],
        description:'<p>Полярная ночь дарует защиту от холода.</p>'},
      {value:'swift',label:'Степной ветер',speed:40,desc:'Скорость 40 футов'},
    ]})
    add(9831,'Южный род',16,{race:50,size_description:'Выберите размер при создании',variants:[
      {value:'s',label:'Маленький',size:'Маленький'},{value:'m',label:'Средний',size:'Средний'},
    ]})
    add(9832,'Магия северного рода',3,{race_ids:[50],subrace_ids:[9830],choice_only:true,
      granted_spells:[{spell:53,level:1,ability:6},{spell:9833,level:3,ability:6}]})
    add(9833,'Ледяное зеркало',5,{lvl:2,desc:'Появится на третьем уровне.'})
  }
  if(flags.includes('--wizard-subclass')){
    data.types.push({id:17,name:'Подклассы',countItems:2})
    Object.assign(data.items.find(i=>i.id===51).data,{subclass_level:1,subclasses:[9820,9821]})
    for(const [id,name] of [[9820,'Школа легенд'],[9821,'Школа песен']]){
      data.items.push({...data.items[0],id,name,nameEn:'School '+id,typeId:17,data:{class:51}})
    }
  }
  if(flags.includes('--wizard-kit')||flags.includes('--wizard-branches')){
    assert(flags.includes('--edition-2024'))
    const blade={id:'blade',label:'Клинок',count:1,options:['Кинжал','Учебный клинок']}
    data.items.find(i=>i.id===51).data.starting_kit=flags.includes('--wizard-branches')?{
      groups:[{id:'loadout',label:'Выбор оружия',options:[
        {id:'money',label:'Монеты',gold:30},
        {id:'pair',label:'Парные клинки',picks:[{...blade,count:2}]},
      ]}],
    }:{fixedPicks:[blade]}
    data.items.push({...data.items[0],id:9806,name:'Кинжал',nameEn:'Dagger',typeId:1,data:{}})
  }
  if(!data.types.some(t=>t.id===1))data.types.push({id:1,name:'Оружие',countItems:1})
  data.items.push({...data.items[0],id:9805,name:'Учебный клинок',nameEn:'Practice blade',typeId:1,
    data:{available_in_starting_shop:true,cost:{value:2,suggest_id:3},weight:1}})
}

export function checkDndCreation(values,name,revised,flags=process.argv){
  assert.equal(values.name,name)
  assert.equal(values.race.id,50)
  assert.equal(values.classes[0].id,51)
  if(flags.includes('--wizard-heritage')){
    assert.equal(values.subrace.id,9830)
    assert.equal(values.race_variant,'cold')
    assert.deepEqual(values.defenses,[{kind:'resistance',damage_type:5}])
    assert.ok(values.abilities_race.some(row=>row.id===9832))
    assert.deepEqual(values.spells.grants.map(g=>[g.id,g.casting_ability]),[[53,6]])
  }
  if(flags.includes('--wizard-magic')){
    assert.equal(values.spells.tabs.length,1)
    const [tab]=values.spells.tabs
    assert.equal(tab.mode,'spellbook')
    assert.equal(tab.casting_ability,6)
    assert.equal(tab.class_item_id,51)
    assert.deepEqual(tab.spells.map(s=>[s.id,s.prepared]).sort((a,b)=>a[0]-b[0]),[[9840,false],[9841,!revised],[9842,!revised]])
    assert.deepEqual(values.spells.grants.map(g=>[g.id,g.tab_key]),[[9844,tab.key]])
  }
  if(flags.includes('--wizard-training')){
    assert.deepEqual(values.abilities_class.find(i=>i.id===9870).choices.focus.slice().sort(),['skill:2','tool:1'])
    assert.deepEqual(values.feature_choices['9870'].slice().sort(),['skill:2','tool:1'])
    assert.equal(values.DEX.skills['2'].up,1)
    assert.equal(values.STR.skills?.['1']?.up??0,0)
    assert.ok(values.proficiencies['Инструменты'].includes('Воровские инструменты'))
  }
  const rollup=flags.includes('--wizard-rollup')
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
  if(flags.includes('--wizard-branches')){
    assert.deepEqual(inventory.filter(i=>[9805,9806].includes(i.item_id)).map(i=>i.item_id).sort(),[9805,9806])
    assert.equal(values.money.amounts[3]??0,flags.includes('--wizard-background')?8:0)
  }
  if(flags.includes('--wizard-background')){
    assert(!inventory.some(i=>i.item_id===9810),'Tool proficiency became an owned item')
    assert.deepEqual(inventory.filter(i=>i.item_id===9811).map(i=>i.count),revised?[3]:[])
    assert.equal(values.money.amounts[2],revised?7:0)
    assert.equal(values.money.amounts[4],revised?2:0)
  }
  if(revised)assert(values.abilities_feats.some(item=>item.id===55))
}

// Android caches one library per source across editions, including when RED is active.
// Keep the server catalogue identical for every run sharing that installation.
export const journeyFlags=['--wizard-background','--wizard-rollup']
export function configureWizardLibrary(data){
  wizardFixture(data,[...journeyFlags,'--edition-2024'])
  for(const item of data.items)item.compatibility=[1,2].map(sourceVersionId=>({sourceVersionId,status:'native'}))
}
