import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const before=[{id:824,uid:'first',count:1},{id:824,uid:'second',count:3}]
const compatibility=[{sourceVersionId:1,version:'2014',status:'native'}]
const writes=[]
const api=fixtureApi(true,{
  configure(data){
    data.types=[...data.types.filter(row=>![1,4,15].includes(row.id)),
      {id:1,name:'Оружие',sourceId:1,fields:[]},
      {id:4,name:'Способности класса',sourceId:1,fields:[]},
      {id:15,name:'Состояния',sourceId:1,fields:[]}]
    data.items.push(
      {id:824,typeId:4,name:'Клеймо',compatibility,data:{max_use:4,repeatable:true,
        feature_actions:[{key:'mark',title:'Клеймить',action_type:'bonus_action',
          uses_resource:true,resource_cost:1,target_kind:'weapon',status_effect_code:'test_mark'}]}},
      {id:829,typeId:15,name:'Метка оружия',compatibility,data:{code:'test_mark'}},
      {id:830,typeId:1,name:'Тестовая рапира',compatibility,data:{attacks:[{dice_id:'d8',count:1}]}},
    )
    data.hero.data.values={name:'Аделина',lvl:{level:2},hp:{current:21,max:29},
      abilities_class:structuredClone(before),weapon:[{uid:'blade',item_id:830}],states:[]}
  },
  beforeSheetReceipt(key,receipt){
    if(key==='hero')writes.push(receipt.patches)
  },
})
await sheetFixture(api,'feature-effect-owner','feature-effect-owner','FeatureEffectOwnerTest')
assert.equal(writes.length,1)
const [charge,status]=writes[0]
assert.equal(writes[0].length,2)
assert.deepEqual(charge.path,['values','abilities_class',{idField:'uid',id:'second'}])
assert.deepEqual(charge.value,{...before[1],count:2,resource_version:1})
assert.deepEqual(status.path,['values','states'])
assert.equal(status.value.length,1)
assert.equal(status.value[0].effect_id,829)
assert.equal(status.value[0].params.weapon_uid,'blade')
assert.deepEqual(status.value[0].source,{kind:'feature_action',item_id:824,
  value_id:'abilities_class',entry_key:'second',label:'Клеймить'})
console.log('Android verified one spent charge and the exact effect owner')
