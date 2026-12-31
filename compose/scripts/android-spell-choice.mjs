import assert from 'node:assert/strict'
import {configurePartySheet} from './fixture-party.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true,{configure:data=>{
  configurePartySheet(data)
  data.playerSheet=true
  data.partyChronicle=[{id:73,actorCharUuid:'hero',actorName:'Аделина',type:'dice_roll',
    authorUserId:8,sessionOwnerUserId:7,action:'Лучи',createdAt:'2026-12-20T08:30:00Z',
    data:{sequence:{revision:2,instances:3,projectile:1,hits:[
      {status:'choice',choices:[{id:1,value:1},{id:2,value:2}],target:{name:'Цель мастера'}},
    ]}}}]
}})
await sheetFixture(api,'spell-choice','spell-choice','SpellChoiceTest')
assert.ok(api.requests.includes('GET /sessions/table/live'))
assert.ok(!api.requests.some(r=>r.endsWith('/sequence')))
console.log('Android opened the pending damage choice from the sheet without submitting it')
