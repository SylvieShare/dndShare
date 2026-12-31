import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'
import {configureWorldNavigation} from './world-navigation-smoke.mjs'

const api=fixtureApi(true,{configure:configureWorldNavigation})
await sheetFixture(api,'world-navigation','world-navigation','WorldNavigationTest#directRoomAndFilteredCursor')
assert.ok(api.requests.includes('GET /sessions/table/world'))
assert.ok(!api.requests.some(r=>/^(PATCH|POST|DELETE|PUT) \/sessions\/table\//.test(r)))
console.log('Android room ancestors and filtered keyboard navigation OK')
