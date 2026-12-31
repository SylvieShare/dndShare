import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true)
await sheetFixture(api,'timer-create','timer-creation','TimerCreationTest#visibilityIsOneShot')
const sent=api.timers.map(({description,durationMs,broadcast})=>({description,durationMs,broadcast}))
assert.deepEqual(sent,[
  {description:'Signal',durationMs:62000,broadcast:true},
  {description:'Hidden',durationMs:600000,broadcast:false},
])
console.log('Android sent one public timer and one private timer')
