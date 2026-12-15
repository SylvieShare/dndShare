import fs from 'node:fs'
import path from 'node:path'
import assert from 'node:assert/strict'
import {root,openRuleServer} from './vue-rules.mjs'

const server=await openRuleServer()
try {
  const {redHealthMaximum,redWoundState,redHumanity}=await server.ssrLoadModule(
    '/src/features/character-editor/settings/cyberpunk-red/derived.js')
  const rows=JSON.parse(fs.readFileSync(path.join(root,'compose/rules/build/test-red/resources.json'),'utf8'))
  assert.equal(rows.length,6)
  const max=redHealthMaximum(5,5)
  for(const row of rows) {
    assert.equal(row.maximum,max)
    assert.equal(row.state,redWoundState(row.hp,max).state)
    const result=redHumanity({baseEmpathy:6,current:row.humanity,maximumLoss:4})
    assert.deepEqual([row.cap,row.empathy,row.below],[result.maximum,result.empathy,result.cyberpsychosis])
  }
  console.log('Vue and Kotlin agree on '+rows.length+' RED resource and wound boundaries')
} finally { await server.close() }
