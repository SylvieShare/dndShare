import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'
import {test} from 'node:test'

const checker=fileURLToPath(new URL('./architecture.mjs',import.meta.url))
const run=(...options)=>execFileSync(process.execPath,[checker,...options],{encoding:'utf8'}).trim()

test('reports production sources separately without changing the Gradle check',()=>{
  const result=run()
  assert.match(result,/^Architecture OK\. Checked \d+ Kotlin files in 4 modules\.$/)
  const output=run('--report')
  assert.ok(output.startsWith(result+'\n'))
  const {modules,largest,review}=JSON.parse(output.slice(result.length))
  assert.deepEqual(Object.keys(modules),['rules','data','shared','androidApp'])
  for(const entry of Object.values(modules)){
    assert.ok(entry.files>0)
    assert.ok(entry.lines>=entry.files)
  }
  assert.ok(largest.length && largest.length<=12)
  for(const [index,row] of largest.entries()){
    if(index)assert.ok(row.lines<=largest[index-1].lines)
    assert.doesNotMatch(row.file,/Test\//i)
    assert.ok(row.file.endsWith('.kt'))
  }
  assert.ok(Array.isArray(review))
  for(const entry of review){
    assert.match(entry.file,/\/commonMain\//)
    assert.ok(entry.name.length>0 && entry.testMentions>=0)
  }
})
