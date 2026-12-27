import {readFileSync,writeFileSync} from 'node:fs'
import {dndNameProfile,randomDndName} from '../../frontend/src/shared/lib/dndNames.js'
import assert from 'node:assert/strict'

// Migration-only comparison with the old name lists. Generate deterministic Kotlin data, without
// bundling an interpreter or including executable JS in the native client.
const source=readFileSync(new URL('../../frontend/src/shared/lib/dndNames.js',import.meta.url),'utf8')
const profiles=[...source.matchAll(/aliases:\s*\[([^\]]+)\]/g)].map(([,row])=>{
  const sample=row.match(/'([^']+)'/)?.[1]
  assert.ok(sample)
  const data=dndNameProfile(sample)
  assert.ok(data.aliases.includes(sample))
  assert.equal(randomDndName(sample,()=>0),data.given[0]+' '+data.family[0])
  return data
})
profiles.push(dndNameProfile(''))
assert.equal(new Set(profiles.map(p=>p.key)).size,profiles.length)
assert.equal(profiles.length,(source.match(/\bgiven:\s*\[/g)??[]).length)
const list=items=>'listOf('+items.map(v=>JSON.stringify(v).replaceAll('$','\\$')).join(',')+')'
const lines=['// Generated from frontend/src/shared/lib/dndNames.js by compose/scripts/export-names.mjs.',
  'package ru.dndshare.client.character','','internal val nameProfiles = listOf(']
for(const row of profiles){
  assert.ok(row.given.length*row.family.length>=80)
  lines.push('    NameProfile('+JSON.stringify(row.key)+','+list(row.aliases??[])+',',
    '        '+list(row.given)+',','        '+list(row.family)+'),')
}
lines.push(')','')
const path=new URL('../rules/src/commonMain/kotlin/ru/dndshare/client/character/NameProfiles.kt',import.meta.url)
if(process.argv.includes('--check'))assert.equal(readFileSync(path,'utf8').replaceAll('\r\n','\n'),lines.join('\n'))
else writeFileSync(path,lines.join('\n'))
console.log('Vue name profiles matched: '+profiles.length)
