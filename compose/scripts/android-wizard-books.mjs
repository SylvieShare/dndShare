import assert from 'node:assert/strict'
import {choiceFixture} from './wizard-choices-smoke.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

assert(process.argv.includes('--wizard-books'))
const api=fixtureApi(true,{configure:choiceFixture})
await sheetFixture(api,'wizard-books','wizard-books','WizardBooksTest')
assert.ok(api.requests.includes('GET /handbook/sync'))
assert.ok(!api.requests.some(r=>r.startsWith('PUT /char')||r.startsWith('POST /char')))
console.log('Android verified wizard book preview, cancellation, dependent selections and restore')
