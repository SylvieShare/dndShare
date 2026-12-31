import fs from 'node:fs'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import {execFileSync} from 'node:child_process'
import {areas,scenarios,evidence,referenceFor} from './registry.mjs'
import {check,inventory} from './check.mjs'
import {loadCaptures} from './captures.mjs'
import {readiness} from './readiness.mjs'
check()
const root = fileURLToPath(new URL('../', import.meta.url))
const output = path.resolve(process.argv[2] || path.join(root,'build/parity.html'))
const gallery = process.argv.includes('--gallery')
const files = process.argv.slice(3).filter(arg=>arg!=='--gallery')
const {captures,images,bundles}=loadCaptures(files,inventory.scenes,gallery)
if(gallery&&!images.length)throw Error('No screenshots to compare')
const revision=execFileSync('git',['describe','--always','--dirty'],{cwd:root,encoding:'utf8'}).trim()
const data = {revision,bundles,areas,scenarios,evidence,shots:captures,gallery,plan:readiness(areas,scenarios,captures)}
const html=fs.readFileSync(path.join(root,'parity/report.html'),'utf8').replace('/*DATA*/',()=>JSON.stringify(data).replaceAll('<','\\u003c'))
fs.mkdirSync(path.dirname(output),{recursive:true})
fs.writeFileSync(output,html)
console.log(output,captures.length,'captures')
if (gallery) {
  const template=fs.readFileSync(path.join(root,'scripts/testdata/review.html'),'utf8')
  const json=JSON.stringify(images.map(row=>({...row,reference:referenceFor(row.key)}))).replaceAll('<','\\u003c')
  fs.writeFileSync(path.join(path.dirname(output),'comparison.html'),template.replace('/*DATA*/',()=>json))
}
