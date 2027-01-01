// Same oversized save and opposing effects for Android and browser checks.
export function configureStatMenu(data){
  // Earlier D&D sheets sometimes only stored a modifier. The visible DEX
  // is still 16. Opening the form or changing a skill must not materialize it.
  const training=data.training.data.values
  training.DEX.value=null
  training.stats={...training.stats,2:3}
  const values=data.hero.data.values
  values.STR.save_bonuses=Array.from({length:24},(_,i)=>({
    name:'Поправка '+(i+1),value:i%2?-1:1,
  }))
  values.states=[{uid:'opposing',effect_id:190,params:{}}]
  data.items.find(item=>item.id===190).data.derived_effects=['advantage','disadvantage'].map(mode=>({
    kind:'roll_mode',mode,ability_ids:[1],scopes:['saving_throw'],
  }))
}

// Added as a state at the end of the metrics scenario, after manual edits.
export function configureConditionBooks(data){
  const {items}=data
  const first=items[0].contentSources[0]
  const second={id:2,name:'Книга мастера',code:'DMG'}
  data.contentSources=[first,second]
  items.find(row=>row.id===190).contentSources=[first]
  items.find(row=>row.id===191).contentSources=[second]
}

export function configureMetrics(data){
  configureConditionBooks(data)
  data.items.find(item=>item.id===190).data.derived_effects=[
    {kind:'speed_bonus',value:5,group:'stride'},
    {kind:'speed_bonus',value:10,group:'stride'},
    {kind:'speed_multiplier',value:1.5},
    {kind:'check_bonus',scopes:['initiative'],value:3},
  ]
}
