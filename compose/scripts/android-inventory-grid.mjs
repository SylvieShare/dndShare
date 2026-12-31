import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

let hero
const api=fixtureApi(true,{configure:data=>{hero=data.hero}})
const original=structuredClone(hero.data.values.items.sections[0].items)
for(const phase of ['move','reopen']){
  await sheetFixture(api,'inventory-'+phase,'inventory-grid','InventoryGridTest#transferThenReopen',['-e','phase',phase])
  const [bag,box]=hero.data.values.items.sections
  assert.deepEqual(bag.items,[original[1]])
  assert.deepEqual(box.items,[original[0]])
  assert.deepEqual(bag.slots,{rope:1})
  assert.deepEqual(box.slots,{chalk:3})
  assert.equal(api.requests.filter(r=>r==='PATCH /char/hero/data').length,1)
  console.log('Android inventory',phase,'kept slot, identity and quantity')
}
