// Offline comparison only. No imports from Vue in the shipped client.
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {redFixture,normalizeRedDocument} from '../scripts/red-fixture.mjs'
import {redInitialSkills,redSkillSpecialization,redStatsFromRolls,RED_METHODS} from '../../frontend/src/features/character-editor/settings/cyberpunk-red/creation.js'
import {RED_ROLES,RED_STATS} from '../../frontend/src/features/character-editor/settings/cyberpunk-red/catalogue.js'
import {finishRedCreation,redCatalogueItem} from '../../frontend/src/features/character-editor/settings/cyberpunk-red/equipment.js'
import {RED_STARTING_KITS} from '../../frontend/src/features/character-editor/settings/cyberpunk-red/startingKits.js'

const matrix=JSON.parse(readFileSync(new URL('../rules/build/test-red/finish-matrix.json',import.meta.url)))
const items=redFixture().map(redCatalogueItem)
assert.deepEqual(matrix.map(({draft:d})=>d.role+'/'+d.method).sort(),
  RED_ROLES.flatMap(({key})=>RED_METHODS.map(m=>key+'/'+m)).sort())

function legacyDraft(d){
  const {role,method,rolls:statRolls,language:nativeLanguage,home:homeArea,specializations}=d
  const choices={nativeLanguage,homeArea,specializations}
  const stats=method==='complete'?Object.fromEntries(RED_STATS.map(({key})=>[key,d.stats[key]??(key==='REF'?8:6)])):
    redStatsFromRolls(role,method,statRolls)
  const skills=redInitialSkills(role,method,choices)
  const native=skills.pop()
  assert.equal(native.specialization,nativeLanguage)
  for(const [key,rank] of Object.entries(d.skills)){
    const row=skills.find(s=>s.key===key)
    if(row)row.rank=rank
    else if(rank>0)skills.push({uid:crypto.randomUUID(),key,rank,specialization:redSkillSpecialization(key,choices)})
  }
  skills.push({...native,rank:d.nativeRank},...d.extraSkills.map(({uid,name,key,rank})=>({uid,key,rank,specialization:name})))
  const kitChoices=Object.fromEntries(RED_STARTING_KITS[role].filter(s=>s.choice).map(s=>[s.choice,d.kit[s.choice]??0]))
  return {...choices,name:d.name,role,method,stats,statRolls,skills,kitChoices,cart:d.cart,roleChoices:d.roleChoices,lifepath:d.life}
}

// Skills are keyed by both the skill and specialization. Preserve order for
// inventory, implants and loaded programs, including their cross references.
function sortSkills(doc){
  doc.values.skills.sort((a,b)=>a.key.localeCompare(b.key)||String(a.specialization).localeCompare(String(b.specialization)))
}

function equipmentDefaults({values}){
  // Compose has a uniform entry schema even for unarmed attacks and implant weapons.
  for(const entry of values.inventory.entries){
    if(entry.linkedCyberUid){
      const implant=values.cyberware.installations.find(row=>row.uid===entry.linkedCyberUid)
      assert.equal(implant.key,entry.key)
      entry.gift=implant.gift
    }else if(['weapon-unarmed','weapon-martial-arts'].includes(entry.key)){
      entry.gift=true
      entry.loaded=0
    }else continue
    entry.ablation={head:0,body:0}
  }
}

for(const {draft,full,partial} of matrix){
  for(const incomplete of [false,true]){
    const input=legacyDraft(draft)
    if(incomplete)input.name=''
    const expected=finishRedCreation(input,items,{incomplete})
    expected.values.lifepath.roleSpecific=draft.roleLife
    const actual=incomplete?partial:full
    for(const extra of draft.extraSkills){
      const saved=actual.values.skills.find(s=>s.uid===extra.uid)
      assert.equal(saved?.specialization,extra.name)
    }
    sortSkills(actual)
    sortSkills(expected)
    equipmentDefaults(expected)
    assert.deepEqual(normalizeRedDocument(actual),normalizeRedDocument(expected),
      draft.role+' '+draft.method+(incomplete?' partial':' full'))
  }
}
console.log('Verified',matrix.length*2,'RED documents against Vue')
