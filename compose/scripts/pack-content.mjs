// Build from reviewed, editable data only. No UI modules, eval or network.
import {mkdirSync, readFileSync, readdirSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {deepStrictEqual, ok} from 'node:assert/strict'

const [input, output] = process.argv.slice(2)
const files = ['creation.json','red.json','rules-2014.json','rules-2024.json','rules-red.json','turn-2014.json','turn-2024.json']
deepStrictEqual(readdirSync(input).sort(), files)
mkdirSync(output, {recursive:true})
for (const name of files) {
  const data = JSON.parse(readFileSync(join(input,name),'utf8'))
  if (name.startsWith('rules-')) ok(data.length && data.every(row=>row.slug && row.title), name)
  if (name.startsWith('turn-')) ok(data.entries.length && data.source, name)
  if (name==='creation.json') ok(data.equipment && data.wealth && data.appearance, name)
  if (name==='red.json') ok(data.templates.length && data.templates.every(row=>row.key && row.tables.length && row.kit.length), name)
  writeFileSync(join(output,name), JSON.stringify(data))
}
