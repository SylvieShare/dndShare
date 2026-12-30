// Compare the values displayed on opening, not just the fields persisted by the wizard.
// Use the Vue sources used by DndCharStat10, the header and the printable sheet.
export async function wizardOpening(server) {
  const load=path=>server.ssrLoadModule('/src/features/character-editor/'+path+'.js')
  const {useCharacterDerivedEffects}=await load('composables/useCharacterDerivedEffects')
  const {initiativeSummary,proficiencySummary,speedSummary}=await load('lib/utilityValues')
  const {deriveEquippedArmor}=await load('blocks/dnd/lib/equippedArmor')
  const {collectCharacterDefenses}=await load('lib/characterDefenses')
  const {collectCharacterHpBonuses}=await load('lib/characterHitPoints')
  const {normalizeHpMaximum,hpMaximum}=await load('blocks/dnd/lib/hp')
  const {abilityScoreWithEffects}=await load('lib/abilityScoreEffects')
  const {abilityModifier,resolveNumValue,sumBonuses}=await server.ssrLoadModule('/src/shared/lib/dnd.js')
  return ({items,version},suggests)=>{
    const byId=new Map(items.map(item=>[String(item.id),item]))
    const catalogue=Object.fromEntries(byId)
    return values=>{
      const effects=useCharacterDerivedEffects({value:values},{value:byId},()=>version)
      const armor=deriveEquippedArmor(values,catalogue,id=>suggests[id]||[],effects.armorRules.value,[],version)
      const untrained=deriveEquippedArmor({...values,proficiencies:{}},catalogue,id=>suggests[id]||[],effects.armorRules.value,[],version)
      const maximum=normalizeHpMaximum(values.hp.max)
      const hpBonuses=collectCharacterHpBonuses(values,byId)
      const context={characterDerivedEffects:effects,characterArmor:{state:armor}}
      const proficiency=proficiencySummary(values.prof_bonus,values.lvl.level).total
      const stats=['STR','DEX','CON','INT','WIS','CHA'].map((key,i)=>{
        const stat=values[key]
        const context={kind:'saving_throw',abilitySuggestId:i+1}
        const total=abilityScoreWithEffects(resolveNumValue(stat.value),i+1,effects.effects.value)
        const modifier=abilityModifier(total)
        const trained=stat.save_up||effects.saveProficiency(i+1).rank>0
        const bonus=effects.bonus('save_bonus',context).total
        return [total,modifier,modifier+(trained?proficiency:0)+sumBonuses(stat.save_bonuses)+bonus]
      })
      return {
        stats,proficiency,armor:armor.total,castingBlocked:armor.castingBlocked,untrainedBlocked:untrained.castingBlocked,stealthDisadvantage:armor.stealthDisadvantage,
        initiative:initiativeSummary(values.initiative,values,context).total,
        speed:speedSummary(values.speed,context).total,
        maximum:hpMaximum({...maximum,bonuses:[...maximum.bonuses,...hpBonuses]}),
        defenses:collectCharacterDefenses(values,byId).map(row=>row.kind+':'+row.damage_type).sort(),
      }
    }
  }
}
