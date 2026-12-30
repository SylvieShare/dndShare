import {readFileSync} from 'node:fs'
import {join} from 'node:path'
import assert from 'node:assert/strict'
import {openRuleServer, root} from './vue-rules.mjs'

// Explicit comparison when a legacy checkout with Vite is available.
const server=await openRuleServer()
try {
  const source=await server.ssrLoadModule('/src/features/character-editor/lib/basicActions.js')
  for (const edition of ['2014','2024']) {
    const file=join(root,'compose/shared/build/generated/playerRules','turn-'+edition+'.json')
    const data=JSON.parse(readFileSync(file,'utf8'))
    const expected=[...source.turnParts,...source.basicActions(edition),source.improvisedAction]
    assert.deepEqual(data.entries,JSON.parse(JSON.stringify(expected)))
    assert.equal(data.source,source.basicActionSources[edition])
  }
  console.log('Both editions of the turn reference match Vue')
} finally { await server.close() }
