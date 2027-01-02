import assert from 'node:assert/strict'
import {mapAssetFixture} from './map-asset-fixture.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const fixture=mapAssetFixture()
await sheetFixture(fixture.api,'map-asset-reload','map-asset-reload','MapAssetReloadTest')
assert.ok(fixture.assetHits.includes(fixture.newer))
assert.ok(!fixture.api.requests.includes('PATCH /maps/library'))
console.log('Android verified the updated asset without losing the selected brush')
