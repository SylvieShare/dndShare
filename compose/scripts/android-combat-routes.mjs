import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true)
await sheetFixture(api,'combat-routes','combat-routes','CombatRoutesTest#combatAndReferenceSurviveRecreation')
assert.ok(api.requests.includes('GET /char/hero'))
assert.ok(!api.requests.some(r=>r==='PATCH /char/hero/data'||r==='POST /char/hero/journals'))
console.log('Android combat and reference survived recreation without editing or creating a journal')
