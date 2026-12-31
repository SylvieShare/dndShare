import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'
import {createdResource} from './creation-requests.mjs'

const api=fixtureApi(true)
for(const phase of ['write','restore','empty']){
  await sheetFixture(api,'catalogue-'+phase,'catalogue-draft','CatalogueDraftTest',['-e','phase',phase])
  assert.ok(!api.requests.some(r=>createdResource(r)||r==='PUT /items'))
  console.log('Android catalogue draft without submission:',phase)
}
