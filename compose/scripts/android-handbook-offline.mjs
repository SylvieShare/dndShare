import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'
import {configureOfflineHandbook} from './handbook-offline-smoke.mjs'

const api=fixtureApi(true,{configure:configureOfflineHandbook})
const run=(backend,phase)=>sheetFixture(backend,'handbook-'+phase,'offline-handbook',
  'CatalogueGroupsTest#handbookSurvivesOfflineRestart',['-e','phase',phase])
await run(api,'online')
assert.equal(api.requests.filter(path=>path==='GET /handbook/sync').length,3)
await run(null,'offline')
console.log('Android handbook, dictionary, filters and search passed in separate processes with server stopped')
