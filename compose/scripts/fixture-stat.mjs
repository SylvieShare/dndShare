// Same oversized save and opposing effects for Android and browser checks.
export function configureStatMenu(data){
  const values=data.hero.data.values
  values.STR.save_bonuses=Array.from({length:24},(_,i)=>({
    name:'Поправка '+(i+1),value:i%2?-1:1,
  }))
  values.states=[{uid:'opposing',effect_id:190,params:{}}]
  data.items.find(item=>item.id===190).data.derived_effects=['advantage','disadvantage'].map(mode=>({
    kind:'roll_mode',mode,ability_ids:[1],scopes:['saving_throw'],
  }))
}
