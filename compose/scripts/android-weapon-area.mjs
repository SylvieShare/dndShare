import assert from 'node:assert/strict'
import {configurePartySheet} from './fixture-party.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const chronicle=[]
let hero
const api=fixtureApi(true,{chronicle,recordSheetEvents:true,configure:data=>{
  configurePartySheet(data)
  data.playerSheet=true
  hero=data.hero
  hero.data.values.lvl={level:4}
  hero.data.values.weapon=[{uid:'blade',item_id:232,magic_item_id:233,count:1,
    params:{magic:{remaining:4,max_use:4}}}]
  const item=data.items.find(row=>row.id===233)
  item.name='Клинок прилива'
  item.data={weapon:{base_item_id:232,magic_bonus:2},attunement:'none',activation:'equipped',
    initial_charges:{mode:'roll',formula:'1d6'},weapon_uses:[
      {key:'wave',title:'Волна',attack_mode:'thrown',range_ft:120,resource_cost:1,
        steps:[{key:'line',title:'Урон волной',kind:'damage',dice_count:2,dice:'d6',damage_type:9,
          save:{ability:2,dc:13,half:true},area:{shape:'line',length_ft:120,width_ft:5}}]}]}
}})
await sheetFixture(api,'weapon-area','weapon-area','WeaponAreaTest')
const state=hero.data.values.weapon[0].params.magic
assert.equal(state.remaining,3)
assert.equal(chronicle.length,1)
const [event]=chronicle
assert.equal(event.type,'dice_roll')
assert.equal(event.data.weaponUseId,state.weapon_use.id)
assert.equal(event.data.stepKey,'line')
assert.equal(event.data.source.instanceUid,'blade')
assert.deepEqual(event.data.result,state.weapon_use.steps[0].result)
assert.deepEqual(event.data.savingThrow,{ability:2,dc:13,onSuccess:'half',results:[]})
console.log('Android direct area damage committed one charge and one matching saving throw')
