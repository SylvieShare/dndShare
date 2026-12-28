// Assembly probes deliberately include advanced feats. Eligibility is tested separately.
import assert from 'node:assert/strict'

function variants(item,items,suggests,api) {
  const definitions=api.actionableItemChoices(item)
  const results=[]
  function visit(index,chosen) {
    if(index===definitions.length) {results.push(chosen);return}
    const choice=definitions[index]
    let options
    switch(choice.source) {
      case 'inline': options=choice.options.map(row=>row.value);break
      case 'suggest': options=suggests[choice.from_suggest_id].map(row=>row.id);break
      case 'suggest_union': options=choice.suggest_sources.flatMap(source=>
        suggests[source.suggest_id].slice(0,2).map(row=>source.prefix+':'+row.id));break
      case 'item': {
        const filter=api.resolvedItemChoiceFilter(choice,chosen)
        options=items.filter(row=>row.typeId===choice.from_item_type_id && filter &&
          api.itemMatchesChoiceFilter(row,filter)).map(row=>row.id)
        break
      }
      default: throw Error('Unsupported choice '+choice.source)
    }
    const count=choice.count
    if(options.length<count)return
    const trials=choice.source==='inline'||choice.from_suggest_id===16?options.length:1
    for(let i=0;i<trials;i++) {
      const selection=options.concat(options).slice(i,i+count)
      visit(index+1,{...chosen,[choice.key]:selection})
    }
  }
  visit(0,{})
  return results
}

export function featCases({items,version},suggests,api,build,spells) {
  const result=[]
  const suggestValue=(type,id)=>suggests[type]?.find(row=>row.id===Number(id))?.value??''
  const stats=['STR','DEX','CON','INT','WIS','CHA']
  const cls=items.find(row=>row.typeId===9)
  const charClass={id:cls.id,name:cls.name,item:cls}
  for(const item of items.filter(row=>row.typeId===7)) {
    const samples=variants(item,items,suggests,api)
    assert(samples.length,item.name+' has no complete choice vector')
    const origin=version==='2024' && item.data.category==='origin'
    const repeat=origin && item.data.repeatable && samples.length>1
    for(const [index,choices] of samples.entries()) {
      const racePick=origin?(repeat?samples[(index+1)%samples.length]:null):choices
      const score=item.data.category==='epic_boon'?20:13
      const values=build({charClass,rulesVersion:version,suggestValue,
        scores:Object.fromEntries(stats.map(key=>[key,score])),
        feats:racePick?[{item,choices:racePick}]:[],originFeat:origin?item:null,
        originFeatChoices:origin?choices:{}}).data.values
      const entries=values.abilities_feats
      // Vue emits both a bare feat row and a mechanical grant, and resolves only
      // the first copy. Compare each owner against Vue’s mechanical rules separately.
      const grants=entries.flatMap((entry,owner)=>{
        const rows=spells.abilitySpellGrantRows([item],{...values,abilities_feats:[entry]})
        return spells.syncAbilityGrantedSpells([],rows).map(g=>[owner,g.id,g.source.kind,g.source.item_id,
          g.casting_ability??null,g.cast_level??null,!!g.slotless,!!g.counts_as_known])
      })
      const expected={
        effects:stats.map(stat=>values[stat].value.bonuses.map(row=>[row.value,
          entries.findIndex(entry=>'feat:'+(entry.uid||entry.id)===row.sourceFeatKey)])),
        hp:values.hp.current,
        feats:entries.map(row=>[row.id,row.count,!!row.uid,row.resource_version??null,row.choices??{}]),
        saves:stats.filter(stat=>values[stat].save_up),
        skills:Object.fromEntries(stats.flatMap(stat=>Object.entries(values[stat].skills||{})
          .filter(([,row])=>row.up).map(([id,row])=>[id,Number(row.up)]))),
        proficiencies:Object.fromEntries(Object.entries(values.proficiencies||{})
          .filter(([,v])=>v.length).map(([key,v])=>[key,[...new Set(v)].sort()])),
        grants:grants.sort(),
      }
      result.push({id:item.id,cls:cls.id,score,racePick,originPick:origin?choices:null,expected})
    }
  }
  return result
}
