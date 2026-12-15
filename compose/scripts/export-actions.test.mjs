import test from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {join} from 'node:path'
import {openRuleServer, root} from './vue-rules.mjs'

// Run after :shared:exportRules. Compare the packaged data with the modules
// resolved by the real frontend, including the edition-specific casting rule.
test('offline turn references follow the character edition', async()=>{
  const server=await openRuleServer()
  try {
    const source=await server.ssrLoadModule('/src/features/character-editor/lib/basicActions.js')
    for (const edition of ['2014','2024']) {
      const file=join(root,'compose/shared/build/generated/playerRules','turn-'+edition+'.json')
      const data=JSON.parse(readFileSync(file,'utf8'))
      const expected=[...source.turnParts,...source.basicActions(edition),source.improvisedAction]
      assert.deepEqual(data.entries,JSON.parse(JSON.stringify(expected)))
      assert.equal(data.source,source.basicActionSources[edition])
      assert.equal(data.entries.length,edition==='2014'?15:17)
      for (const id of ['study','influence']) assert.equal(data.entries.some(it=>it.id===id),edition==='2024')
      assert.equal(data.entries.slice(0,4).map(it=>it.id).join('/'),'action/movement/bonus/reaction')
    }
  }finally{await server.close()}
})
