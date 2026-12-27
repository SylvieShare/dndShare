import fs from 'node:fs'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import {execFileSync} from 'node:child_process'
import {areas,scenarios,evidence,referenceFor} from './registry.mjs'
import {check,inventory} from './check.mjs'
import {readiness} from './readiness.mjs'
check()
const root = fileURLToPath(new URL('../', import.meta.url))
const output = path.resolve(process.argv[2] || path.join(root,'build/parity.html'))
const shots = new Map()
const images = new Map()
const gallery = process.argv.includes('--gallery')
for(const name of process.argv.slice(3).filter(arg=>arg!=='--gallery')){
  const rows=JSON.parse(fs.readFileSync(name,'utf8'))
  for(const row of rows){
    const {key,width,client,warnings,file}=row
    if (!inventory.scenes.includes(key) || ![0,1].includes(client) || !Number.isInteger(width) || !Array.isArray(warnings))
      throw Error('Unexpected capture '+key)
    const id=[key,width,client].join('/')
    shots.set(id,{key,width,client,warnings})
    if(gallery){
      if (file!==['vue','compose'][client]+'-'+key+'-'+width+'.png')throw Error('Unexpected image name')
      const image=fs.readFileSync(path.join(path.dirname(name),file),'base64')
      images.set(id,{...row,reference:referenceFor(key),image})
    }
  }
}
for(const {key,width,client} of shots.values()){
  if(!shots.has([key,width,1-client].join('/')))throw Error('Missing matching capture '+key+' '+width)
}
const revision=execFileSync('git',['describe','--always','--dirty'],{cwd:root,encoding:'utf8'}).trim()
const captures=[...shots.values()]
const data = {revision,areas,scenarios,evidence,shots:captures,gallery,plan:readiness(areas,scenarios,captures)}
const html=fs.readFileSync(path.join(root,'parity/report.html'),'utf8').replace('/*DATA*/',()=>JSON.stringify(data).replaceAll('<','\\u003c'))
fs.mkdirSync(path.dirname(output),{recursive:true})
fs.writeFileSync(output,html)
console.log(output,shots.size,'captures')
if (gallery) {
  if(!images.size)throw Error('No screenshots to compare')
  const template=fs.readFileSync(path.join(root,'scripts/testdata/review.html'),'utf8')
  const json=JSON.stringify([...images.values()]).replaceAll('<','\\u003c')
  fs.writeFileSync(path.join(path.dirname(output),'comparison.html'),template.replace('/*DATA*/',()=>json))
}
