import assert from 'node:assert/strict'
import {configureNoteRoll} from './rich-roll-smoke.mjs'
import {configurePartySheet} from './fixture-party.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const notes=process.argv.includes('--notes')
for(const kind of (notes?['v20','red']:['v20','red','dnd'])){
  const api=fixtureApi(true,{configure:data=>{
    configurePartySheet(data,kind==='red'?data.runner:kind==='v20'?data.heroes.get('night'):null)
    data.playerSheet=true
    if(notes)configureNoteRoll(data,kind)
  }})
  await sheetFixture(api,kind,(notes?'note-':'party-')+kind,
    notes?'DescriptionRollTest#personalFormulaSharesOnlyAfterConsent':'SheetPartyTest',
    ['-e','rotate',String(process.argv.includes('--rotate'))])
  assert.ok(api.requests.includes('GET /char/hero/interactions'))
  assert.ok(api.requests.includes('GET /sessions/table/live'))
  if(notes)assert.equal(api.requests.filter(r=>r==='POST /sessions/table/events').length,1)
  else assert.ok(api.requests.includes('GET /sessions/table'))
  assert.ok(api.requests.every(request=>!request.startsWith('PATCH /char/hero/data')))
  console.log(notes?'Shared personal formula once':'Sheet menu after recreation and session navigation verified',kind)
}
