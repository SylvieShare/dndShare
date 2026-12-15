import fs from 'node:fs'
import path from 'node:path'
import assert from 'node:assert/strict'
import {root,openRuleServer} from './vue-rules.mjs'

const server=await openRuleServer()
try {
  const base='/src/features/character-editor/settings/vtm/'
  const {default:stats}=await server.ssrLoadModule(base+'points.js')
  const {default:fields}=await server.ssrLoadModule(base+'identity.js')
  const {sumBonuses}=await server.ssrLoadModule('/src/shared/lib/dnd.js')
  const test=JSON.parse(fs.readFileSync(path.join(root,'compose/rules/build/test-vampire/client.json'),'utf8'))
  const names=v=>v.replaceAll(' ','').replaceAll('ё','е')
  const keys=Object.keys(stats).filter(k=>stats[k].type==='LINE_POINTS')
  assert.deepEqual(Object.keys(test.points).sort(),keys.sort())
  for(const [key,row] of Object.entries(test.points)) {
    assert.equal(names(row.label),names(stats[key].content.title),key)
    assert.equal(row.limit,stats[key].content.max,key)
  }
  for(const key of ['disciplines','backgrounds']) {
    assert.equal(test[key].length,stats[key].content.rows)
    assert.equal(test[key].at(-1).value,stats[key].content.max)
  }
  assert.equal(fields.money.preset[0].id,1)
  assert.equal(fields.blood_pool.content.default,20)
  for(const entry of test.xp)assert.equal(entry.total,entry.data.base+sumBonuses(entry.data.bonuses))
  console.log('Vue and Kotlin agree on '+keys.length+' V20 scores, rank lists and XP totals')
} finally { await server.close() }
