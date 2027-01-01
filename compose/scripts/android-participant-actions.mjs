import assert from 'node:assert/strict'
import {defenseFixture} from './participant-defenses-smoke.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api = fixtureApi(true, {configure: defenseFixture})
await sheetFixture(api, 'participant-actions', 'participant-defenses',
  'ParticipantDefensesTest#sameGoValuesInPartyAndEncounter')
assert.ok(api.requests.includes('GET /char/hero'))
assert.ok(!api.requests.some(request => /^(PATCH|DELETE) /.test(request)))
console.log('Android verified defenses, palette and the master health calculator')
