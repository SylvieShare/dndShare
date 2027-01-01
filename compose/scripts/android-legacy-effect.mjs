import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const first={effect_id:190,source:{label:'След первой печати'},note:'Снять'}
const second={effect_id:190,source:{label:'След второй печати'},note:'Сохранить'}
const writes=[]
const api=fixtureApi(true,{
  configure(data) {
    data.hero.data.values.states=[first,second]
  },
  beforeSheetReceipt(key,receipt){
    if(key==='hero')writes.push(receipt.patches)
  },
})
await sheetFixture(api,'legacy-effect','legacy-effect','LegacyEffectTest')
assert.deepEqual(writes,[[{op:'set',path:['values','states'],value:[second]}]])
console.log('Android verified one imported effect was removed and the other copy was preserved')
