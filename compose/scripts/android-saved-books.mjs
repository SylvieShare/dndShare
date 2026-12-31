import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true)
await sheetFixture(api,'saved-books','saved-books','CatalogueGroupsTest#directCollectionKeepsEditionBooksUntilExplicitReset')
assert.ok(!api.requests.some(r=>r.startsWith('PUT /account/game-context')))
console.log('Android saved books, link override and explicit reset survived recreation')
