import assert from 'node:assert/strict'
import {configureMetrics} from './fixture-stat.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true,{configure:configureMetrics})
await sheetFixture(api,'conditions','condition-books','ConditionBooksTest')
assert.ok(api.requests.includes('GET /char/hero'))
assert.ok(!api.requests.some(r=>r.startsWith('PATCH /char/hero')))
console.log('Android verified condition filters and cancellation without saving')
