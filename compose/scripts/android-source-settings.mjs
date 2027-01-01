import assert from 'node:assert/strict'
import {configureMetrics} from './fixture-stat.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true,{configure:configureMetrics})
await sheetFixture(api,'source-settings','source-settings','SheetSourceSettingsTest')
assert.ok(api.requests.includes('GET /char/hero'))
assert.equal(api.requests.filter(r=>r==='PATCH /char/hero/data').length,1)
console.log('Android verified character sources and one settings write')
