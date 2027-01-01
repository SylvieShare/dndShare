import assert from 'node:assert/strict'
import {reviewChoices} from './wizard-picks-review.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true,{configure:reviewChoices})
await sheetFixture(api,'wizard-picks','wizard-picks','WizardSpellPreviewTest')
assert.ok(api.requests.includes('GET /handbook/sync'))
assert.ok(!api.requests.some(r=>/^(PUT|PATCH|POST|DELETE) \/chars?\b/.test(r)))
console.log('Android verified the read-only spell card at the selection limit')
