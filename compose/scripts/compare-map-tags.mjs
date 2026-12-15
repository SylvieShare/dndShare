import fs from 'node:fs'
import path from 'node:path'
import assert from 'node:assert/strict'
import {root,openRuleServer} from './vue-rules.mjs'

const server=await openRuleServer()
try {
  const {availableMapTags,matchesMapTags,normalizedMapTags}=
    await server.ssrLoadModule('/src/features/maps/lib/mapTags.js')
  const {maps,tags,samples}=JSON.parse(fs.readFileSync(path.join(root,'compose/rules/build/test-maps/tags.json'),'utf8'))
  assert.deepEqual(availableMapTags(maps),tags)
  for(const sample of samples) {
    const matched=maps.filter(m=>matchesMapTags(m,sample.query,sample.selected)).map(m=>m.name)
    assert.deepEqual(matched,sample.expected)
  }
  assert.deepEqual(normalizedMapTags([' Лес ','лес','', 'Тёмный\u00a0  зал']),['Лес','Тёмный зал'])
  assert.deepEqual(normalizedMapTags(['🌲'.repeat(64)]),['🌲'.repeat(64)])
  assert.throws(()=>normalizedMapTags(['🌲'.repeat(65)]))
  console.log('Vue and Kotlin agree on '+samples.length+' map filters, tag case and Unicode length')
} finally { await server.close() }
