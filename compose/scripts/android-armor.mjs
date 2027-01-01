import assert from 'node:assert/strict'
import {configureEquipmentSource} from './metrics-smoke.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true,{configure:configureEquipmentSource})
await sheetFixture(api,'armor','equipment-source','EquipmentSourceTest')
assert.ok(api.requests.includes('GET /char/hero'))
assert.ok(!api.requests.some(r=>r.startsWith('PATCH /char/hero')))
console.log('Android verified the armor breakdown without mutating equipment')
