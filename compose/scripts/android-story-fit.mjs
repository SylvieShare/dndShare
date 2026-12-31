import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true)
for(const phase of ['fit','zoom']){
  const start=api.requests.length
  await sheetFixture(api,'story-'+phase,'story-fit','StoryRecoveryTest#explicitFitPersistsAndManualZoomTakesOver',['-e','phase',phase])
  assert.ok(api.requests.slice(start).includes('GET /sessions/table/scenes/11/block-graph'))
  assert.ok(!api.requests.some(r=>r.startsWith('PATCH /sessions/table')))
  console.log('Story camera',phase,'applied without changing the graph')
}
