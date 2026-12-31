import assert from 'node:assert/strict'
import {configurePartySheet} from './fixture-party.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true,{configure:data=>{
  configurePartySheet(data)
  data.playerSheet=true
}})
let attempts=0
await sheetFixture({requests:api.requests,handle(req,res){
  if(req.method!=='DELETE'||req.url!=='/api/sessions/table/leave')return api.handle(req,res)
  attempts++
  res.writeHead(409,{'Content-Type':'application/json'})
  res.end(JSON.stringify({type:'ConflictException',desc:'Сначала завершите ожидающие передачи предметов в событиях листа'}))
}},'membership','membership','MembershipTest')
assert.equal(attempts,2)
assert.ok(!api.requests.some(r=>r.startsWith('DELETE ')))
console.log('Android showed both conflicts inside the leave dialog and cleared them on dismissal')
