// Distinct keys and catalogue records matter for expansion, drag targets and spell order.
export function configureHeavySheet({hero,items,spark}) {
  const values=hero.data.values
  const blade=items.find(item=>item.id===232)
  values.weapon=Array.from({length:24},(_,i)=>{
    const id=80000+i
    items.push({...blade,id,name:'Клинок '+(i+1)})
    return {uid:'blade-'+i,item_id:id,proficient:true,params:{magic_bonus:1+i%3}}
  })
  values.spells.tabs[0].spells=Array.from({length:40},(_,i)=>{
    const id=81000+i
    items.push({...spark,id,name:'Огонь '+(i+1),data:{...spark.data,lvl:1+Math.floor(i/10)}})
    return {key:'spark-'+i,id}
  })
}
