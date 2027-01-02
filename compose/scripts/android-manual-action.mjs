import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const original={uid:'previous',title:'Сохранённое действие',action_type:'action',
  description:'<b>Прежнее описание</b>',requirements:['Прежнее условие'],extra:{legacy:true}}
const writes=[]
const api=fixtureApi(true,{
  configure(data) {
    data.hero.data.values={name:'Аделина',lvl:{level:1},hp:{current:21,max:29},actions:[original]}
  },
  beforeSheetReceipt(key,receipt){
    if(key==='hero')writes.push(receipt.patches)
  },
})
await sheetFixture(api,'manual-action','manual-action','ManualActionTest')
assert.equal(writes.length,2)
assert.ok(writes.every(patches=>patches.length===1 && patches[0].op==='set' &&
  patches[0].path.join('/')==='values/actions'))
const [created,converted]=writes.map(([patch])=>patch.value)
assert.equal(created.length,2)
assert.deepEqual(created[0],original)
const action=created[1]
assert.match(action.uid,/^[0-9a-f-]{36}$/)
assert.deepEqual(action,{
  uid:action.uid,title:'Подготовить ритуал',description:'',action_type:'timed',
  time:{kind:'minutes',value:10},requirements:['Свободная рука','Компоненты'],
})
const {time,...rest}=action
assert.deepEqual(converted,[original,{...rest,action_type:'reaction'}])
console.log('Android verified timed action, requirements, cancel and type change')
