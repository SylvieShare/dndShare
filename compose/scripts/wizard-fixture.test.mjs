import {test} from 'node:test'
import assert from 'node:assert/strict'
import {fixtureData} from './fixture-data.mjs'
import {checkDndCreation,configureWizardLibrary,journeyFlags,wizardFixture} from './wizard-fixture.mjs'

test('one Android source catalogue contains all wizard grants for both editions',()=>{
  const data=fixtureData()
  configureWizardLibrary(data)
  for(const id of [50,51,52,54,55,9805,9810,9811]){
    const entries=data.items.filter(i=>i.id===id)
    assert.equal(entries.length,1)
    assert.deepEqual(entries[0].compatibility.map(c=>c.sourceVersionId),[1,2])
  }
  assert.equal(data.items.find(i=>i.id===52).data.origin_feat_id,55)
  assert.equal(data.items.find(i=>i.id===9805).data.available_in_starting_shop,true)
})

test('the same purchase must preserve 2024 background items and replace 2014 gear',()=>{
  for(const revised of [false,true]){
    const v={name:'Руна',race:{id:50},classes:[{id:51}],
      hp:{current:revised?13:11,max:{base:10,bonuses:[]},history:[{gain:10}]},
      speed:{base:30},abilities_race:[{id:54}],abilities_feats:revised?[{id:55}]:[],
      weapon:[{item_id:9805}],items:{equipped:revised?[{item_id:9811,count:3}]:[]},
      money:{amounts:{2:revised?7:0,4:revised?2:0}}}
    const check=()=>checkDndCreation(v,'Руна',revised,journeyFlags)
    check()
    v.items.equipped.push({item_id:9810})
    assert.throws(check,/proficiency/)
    v.items.equipped.pop()
    v.weapon=[]
    assert.throws(check,/Purchase missing/)
  }
})

test('branch selection grants two blades without the alternative gold',()=>{
  const flags=['--edition-2024','--wizard-branches','--wizard-subclass']
  const data=fixtureData()
  wizardFixture(data,flags)
  const {starting_kit,subclasses}=data.items.find(i=>i.id===51).data
  assert.equal(subclasses.length,2)
  const [coins,pair]=starting_kit.groups[0].options
  assert.equal(pair.picks[0].count,2)
  const v={name:'Руна',race:{id:50},classes:[{id:51}],hp:{current:10},abilities_feats:[{id:55}],
    weapon:[{item_id:9805},{item_id:9806}],money:{amounts:{}}}
  const check=()=>checkDndCreation(v,'Руна',true,flags)
  check()
  v.money.amounts[3]=coins.gold
  assert.throws(check,assert.AssertionError)
  v.money.amounts[3]=0
  v.weapon.pop()
  assert.throws(check,assert.AssertionError)
})

test('heritage variants require the selected defense and only first level spells',()=>{
  const flags=['--wizard-heritage']
  const data=fixtureData()
  wizardFixture(data,flags)
  const north=data.items.find(i=>i.id===9830)
  const source=data.items.find(i=>i.id===9832)
  const variant=north.data.variants[0]
  assert.equal(variant.value,data.items.find(i=>i.id===50).data.variants[0].value)
  assert.equal(source.data.choice_only,true)
  const v={name:'Руна',race:{id:50},subrace:{id:north.id},race_variant:variant.value,
    classes:[{id:51}],hp:{current:10},abilities_race:[{id:source.id}],
    spells:{grants:[{id:53,casting_ability:6}]},defenses:variant.defenses,weapon:[{item_id:9805}]}
  const check=()=>checkDndCreation(v,'Руна',false,flags)
  check()
  v.spells.grants.push({id:9833,casting_ability:6})
  assert.throws(check,assert.AssertionError)
  v.spells.grants.pop()
  v.defenses=[]
  assert.throws(check,assert.AssertionError)
})

test('cantrips, written spells and always granted spells keep distinct preparation rules',()=>{
  const flags=['--wizard-magic']
  const data=fixtureData()
  wizardFixture(data,flags)
  for(const revised of [false,true]){
    const tab={key:'class:51',class_item_id:51,casting_ability:6,mode:'spellbook',
      spells:[{id:9840,prepared:false},{id:9842,prepared:!revised},{id:9841,prepared:!revised}]}
    const spells={tabs:[tab],grants:[{id:9844,tab_key:tab.key}]}
    const v={name:'Руна',race:{id:50},classes:[{id:51}],hp:{current:10},
      abilities_feats:[{id:55}],weapon:[{item_id:9805}],spells}
    const check=()=>checkDndCreation(v,'Руна',revised,flags)
    check()
    tab.spells[1].prepared=revised
    assert.throws(check,assert.AssertionError)
    tab.spells[1].prepared=!revised
    spells.grants.push({id:9845,tab_key:tab.key})
    assert.throws(check,assert.AssertionError)
  }
})

test('mixed expertise keeps tool and skill identities and stores the base skill rank once',()=>{
  const flags=['--wizard-training']
  const data=fixtureData()
  wizardFixture(data,flags)
  const feature=data.items.find(i=>i.id===9870)
  assert.deepEqual(feature.data.choices[0].suggest_sources.map(s=>s.suggest_id),[15,5])
  const values={name:'Руна',race:{id:50},classes:[{id:51}],hp:{current:10},weapon:[{item_id:9805}],
    abilities_class:[{id:9870,choices:{focus:['tool:1','skill:2']}}],feature_choices:{9870:['skill:2','tool:1']},
    DEX:{skills:{2:{up:1}}},STR:{},proficiencies:{'Инструменты':['Воровские инструменты']}}
  const check=()=>checkDndCreation(values,'Руна',false,flags)
  check()
  values.DEX.skills[2].up=2
  assert.throws(check,assert.AssertionError)
  values.DEX.skills[2].up=1
  values.abilities_class[0].choices.focus=['skill:1','skill:2']
  assert.throws(check,assert.AssertionError)
})
