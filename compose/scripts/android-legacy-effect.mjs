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
assert.equal(writes.length,1)
assert.equal(writes[0].length,1)
const [{op,path,value}]=writes[0]
assert.equal(value.length,2)
const [kept,{uid,...ended}]=value
assert.deepEqual({op,path,kept,ended},{
  op:'set',path:['values','states'],kept:second,
  ended:{effect_id:191,source:{kind:'effect',item_id:190,label:'Покров'},
    params:{},duration:{kind:'rounds',rounds:2},concentration:false},
})
assert.match(uid,/^[0-9a-f-]{36}$/)
console.log('Android verified one imported effect was removed, the other copy was preserved and the end effect applied once')
