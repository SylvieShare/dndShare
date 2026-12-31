import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'
import {configurePublicHealth} from './master-sheet-smoke.mjs'

const phase=process.argv.includes('--large')?'large':process.argv.includes('--down')?'down':'healthy'
const api=fixtureApi(true,{configure:data=>configurePublicHealth(data,phase!=='healthy',phase==='large')})
await sheetFixture(api,'public-health-'+phase,'master-sheet','PublicHealthTest',['-e','phase',phase])
assert.ok(api.requests.includes('GET /char/hero'))
assert.ok(!api.requests.some(r=>/^(PATCH|PUT|POST|DELETE) \/char\/hero/.test(r)))
console.log('Public health and history readable without edits:',phase)
