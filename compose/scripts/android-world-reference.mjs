import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'
import {configureWorldReference} from './world-reference.mjs'

const api=fixtureApi(true,{configure:configureWorldReference})
await sheetFixture(api,'world-reference','world-reference','WorldReferenceTest#creatureOpensInsideTheSession')
assert.equal(api.requests.filter(r=>r==='GET /sessions/table/world').length,1)
assert.ok(!api.requests.some(r=>/^(PATCH|POST|DELETE|PUT) \/sessions\/table\/(npcs|locations|quests)/.test(r)))
console.log('Android NPC creature opened and dismissed in the same world view')
