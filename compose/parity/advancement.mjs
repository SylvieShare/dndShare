import assert from 'node:assert/strict'

// Use the same Vue helpers as the level-up dialog, without a running website.
export async function advancementVectors(server,edition) {
  const load=path=>server.ssrLoadModule('/src/features/character-editor/'+path)
  const {abilityUseTotal}=await server.ssrLoadModule('/src/shared/lib/dndAbilityUses.js')
  const {featuresForBinding}=await load('settings/dnd/creation/progression.js')
  const {grantedSpellsAt,parseAsiLevels,MULTICLASS_PROFICIENCY_GRANTS,MULTICLASS_PROFICIENCY_CHOICES,multiclassProficiencyKey}=await load('blocks/dnd/lib/levelUp.js')
  const {spellcastingRulesAt}=await load('blocks/dnd/lib/spellcastingRules.js')
  const {computeSpellSlotPools,maximumSpellLevelForEntry}=await load('blocks/dnd/lib/multiclassSpellcasting.js')
  const selection=await load('lib/selectedAbilities.js')
  const {abilitySelectionCount,abilityReplacementCount,selectedAbilityEligibility}=selection
  const choiceRules=await server.ssrLoadModule('/src/features/items/lib/itemChoices.js')
  const {abilitySpellGrantRows,syncAbilityGrantedSpells}=await load('blocks/dnd/lib/abilitySpellGrants.js')
  const byType=type=>edition.items.filter(i=>i.typeId===type)
  const catalogue=Object.fromEntries(edition.items.map(item=>[item.id,item]))
  const features=byType(4),branches=byType(17),seen=new Set(),rows=[]
  edition.abilitySets=selectionCases(edition,selection,choiceRules)
  const ids=list=>[...new Set(list)].sort((a,b)=>a-b)
  for(const cls of byType(9)){
    const bound=branches.filter(b=>Number(b.data.class?.id??b.data.class)===cls.id ||
      cls.data.subclasses?.some(ref=>Number(ref.id??ref)===b.id))
    for(const branch of [null,...bound]){
      if(branch)seen.add(branch.id)
      const start=branch?Number(cls.data.subclass_level||1):1
      const binding={classId:cls.id,subclassId:branch?.id}
      for(let level=start;level<=20;level++){
        const entry={id:cls.id,level,subclass:branch?{id:branch.id}:null}
        const slots=computeSpellSlotPools([entry],catalogue)
        const rules=spellcastingRulesAt(branch,level)||spellcastingRulesAt(cls,level)
        const all=featuresForBinding(features,binding,level)
        const exact=featuresForBinding(features,binding,level,{cumulative:false})
        const values={lvl:{level},classes:[entry],abilities_class:all.map(({id})=>({id}))}
        const counterValues={...values}
        for(const [index,key] of ['STR','DEX','CON','INT','WIS','CHA'].entries())
          counterValues[key]={value:{base:10+index*2,bonuses:[]}}
        const counters=[...all].sort((a,b)=>a.id-b.id).flatMap(feature=>[feature.data,...(feature.data.use_resources??[])].map((rule,index)=>
          [feature.id,index,abilityUseTotal(rule,counterValues,{},feature.data)]))
        const choices=all.filter(f=>f.data.ability_selection).map(f=>[f.id,abilitySelectionCount(f,level),abilityReplacementCount(f,values)])
        const grantedAbilities=syncAbilityGrantedSpells([],abilitySpellGrantRows(all,values))
        const grants=grantedAbilities.map(g=>g.key)
        const eligible=choices.map(([parentId])=>[parentId,ids(features.filter(f=>
          Number(f.data.selection_parent_id?.id??f.data.selection_parent_id)===parentId &&
          selectedAbilityEligibility(f,catalogue[parentId],{...values,spells:{grants:grantedAbilities}}).eligible
        ).map(f=>f.id))])
        for(const picked of branch&&level>start?[false,true]:[!!branch]){
          const sources=[cls,branch].filter(Boolean)
          const options=sources.flatMap(i=>i.data.granted_spells||[]).map(r=>r.option).filter(Boolean)
          const granted=options=>ids(grantedSpellsAt(sources,level,{exact:!picked&&level>1,options}).map(g=>g.spellId))
          rows.push({classId:cls.id,subclassId:branch?.id,level,picked,counters,
            abilities:ids([...exact,...(picked?all.filter(f=>f.data.subclass_ids?.length):[])].map(i=>i.id)),
            all:ids(all.map(i=>i.id)),choices,eligible,grants,options,spells:granted([]),withOptions:granted(options),
            slots:slots.totals.filter(Boolean),pact:slots.pact?[slots.pact.slotLevel,slots.pact.count]:[],
            maxCircle:maximumSpellLevelForEntry(entry,catalogue),asi:parseAsiLevels(cls.data.asi_levels).includes(level),
            rules:rules?[rules.selectionMode,rules.listClassId??cls.id,rules.cantripsKnown,rules.spellsKnown,
              rules.levelUpChoices,rules.unrestrictedSpells,ids(rules.allowedSchoolIds)]:null})
        }
      }
    }
  }
  assert.equal(seen.size,branches.length,'Unbound subclass in '+edition.version)
  console.log(edition.version,byType(9).length,'classes,',seen.size,'subclasses,',rows.length,'advancement vectors')
  const pairs=[]
  const classes=byType(9)
  edition.training=classes.map(cls=>{
    const key=multiclassProficiencyKey(cls)
    const picks={}
    if(MULTICLASS_PROFICIENCY_CHOICES[key]){
      for(const [input,field] of [['multiclassSkill','skill_choice'],['multiclassTool','tool_prof_choice']]){
        const allowed=cls.data[field]?.from
        if(allowed?.length)picks[input]=ids(allowed)
      }
      assert(Object.keys(picks).length,'No catalogue choices for '+key)
    }
    return {id:cls.id,grants:MULTICLASS_PROFICIENCY_GRANTS[key]??{},picks}
  })
  for(const [index,first] of classes.entries()) for(const second of classes.slice(index+1)){
    for(const [a,b] of [[1,1],[3,7],[9,11]]){
      const entries=[{id:first.id,level:a},{id:second.id,level:b}]
      const {totals,pact}=computeSpellSlotPools(entries,catalogue)
      pairs.push({entries,slots:totals.filter(Boolean),pact:pact?[pact.slotLevel,pact.count]:[]})
    }
  }
  edition.multiclass=pairs
  console.log(edition.version,pairs.length,'multiclass slot vectors')
  return rows
}

// Exercise every catalogue child in one full set at its parent's final capacity.
// Build the prerequisite choices explicitly so the comparison also covers dependent rows.
function selectionCases({version,items},rules,api){
  const cases=[]
  const byId=new Map(items.map(item=>[item.id,item]))
  for(const item of items.filter(row=>row.typeId===4 && rules.isSelectedAbility(row))){
    const parent=byId.get(Number(rules.selectionParentId(item)))
    const count=rules.abilitySelectionCount(parent,20)
    const group=items.filter(row=>rules.selectionParentId(row)===String(parent.id))
    const req=item.data.selection_requirements??{}
    const base=[{id:parent.id}]
    const selected=new Set([item.id])
    for(const need of req.abilities??[]){
      if(group.some(row=>row.id===need.id))selected.add(need.id)
      else base.push({id:need.id})
    }
    for(const need of req.choices??[])base.push({id:need.item_id,choices:{[need.key]:[need.values[0]]}})
    for(const row of group){
      if(selected.size>=count)break
      if(!row.data.selection_requirements&&!api.actionableItemChoices(row).length)selected.add(row.id)
    }
    assert.equal(selected.size,count,item.name)
    const known=(req.spells??[]).map(row=>({id:row.id}))
    const answers=[...selected].map(id=>{
      const choices={}
      for(const rule of api.actionableItemChoices(byId.get(id))){
        assert.equal(rule.source,'item')
        const filter=api.resolvedItemChoiceFilter(rule,choices)
        choices[rule.key]=items.filter(row=>row.typeId===rule.from_item_type_id &&
          api.itemMatchesChoiceFilter(row,filter)).slice(0,rule.count).map(row=>row.id)
        assert.equal(choices[rule.key].length,rule.count,item.name)
        for(const picked of choices[rule.key])known.push({id:picked})
      }
      return {id,choices}
    })
    const values={lvl:{level:20},classes:[{id:parent.data.level_class_id,level:20}],
      abilities_class:base,spells:{tabs:[{key:'test',spells:known}],grants:[]}}
    const state=rules.abilitySelectionState(parent,values,items,answers,[])
    assert(state.ready,item.name+' '+state.errors.join(' '))
    const updated=rules.applyAbilitySelection(values,parent,answers,items)
    cases.push({parent:parent.id,target:item.id,values,answers,expected:updated.abilities_class.map(row=>row.id)})
  }
  console.log(version,cases.length,'completed ability sets')
  return cases
}
