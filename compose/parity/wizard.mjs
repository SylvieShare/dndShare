// Explicit, read-only snapshot. Ordinary Gradle builds never contact the game API.
import {createRequire} from 'node:module'
import {fileURLToPath,pathToFileURL} from 'node:url'
import fs from 'node:fs/promises'
import path from 'node:path'
import assert from 'node:assert/strict'

const root=fileURLToPath(new URL('../../frontend/',import.meta.url))
const output=fileURLToPath(new URL('../build/creation-parity/',import.meta.url))
const {createServer}=await import(pathToFileURL(createRequire(path.join(root,'package.json')).resolve('vite')))
const itemTypes=[1,2,3,4,5,7,8,9,10,11,12,13,14,16,17,18,19]
async function get(route) {
  const reply=await fetch('https://dndshare.ru/api/'+route,{signal:AbortSignal.timeout(30000),redirect:'error'})
  if(!reply.ok) throw Error(route+' HTTP '+reply.status)
  return reply.json()
}
async function snapshot() {
  const game=(await get('sources')).sources.find(source=>source.name==='DND5e')
  const editions=[]
  for(const version of ['2014','2024']) {
    const id=game.versions.find(row=>String(row.version)===version).id
    const items=[]
    for(const type of itemTypes) {
      const seen=new Set()
      for(let offset=0;;) {
        const {items:page}=await get('items?sourceId='+game.id+'&sourceVersionId='+id+'&typeId='+type+'&limit=500&offset='+offset)
        if(!page.length)break
        for(const row of page){
          assert(!seen.has(row.id),'Repeated item from pagination '+row.id)
          seen.add(row.id)
          if(!row.userId && !row.hidden)items.push(row)
        }
        offset+=page.length
      }
    }
    editions.push({version,id,items})
  }
  const suggests={}
  for(const type of [3,4,5,6,7,12,15,16])suggests[type]=(await get('suggest/'+type)).items.filter(row=>!row.userId)
  const red=(await get('cyberpunk-red/catalogue')).items.filter(row=>!row.userId&&!row.hidden)
  return {editions,suggests,red,loadedAt:new Date().toISOString()}
}
const select=item=>item?{id:item.id,name:item.name,item}:null
function children(parent,options,key) {
  const rows=options.filter(row=>Number(row.data[key]?.id??row.data[key])===parent.id)
  return rows.length?rows:[null]
}
function vectors({version,items},build) {
  const byType=type=>items.filter(item=>item.typeId===type)
  const races=byType(8),classes=byType(9),subs=byType(16),specialties=byType(17),bg=byType(11)
  assert(races.length && classes.length && bg.length,'Incomplete edition '+version)
  const cases=[]
  for(const race of races) for(const sub of children(race,subs,'race')) {
    for(const variant of (race.data.variants?.length?race.data.variants:[null])) {
      for(const cls of classes) for(const spec of (cls.data.subclass_level===1?children(cls,specialties,'class'):[null])) {
        const chosen={race:select(race),charClass:select(cls),subrace:select(sub),subclass:select(spec),background:select(bg[cases.length%bg.length])}
        const raceVariant=variant?.value??''
        const result=build({...chosen,rulesVersion:version,raceVariant,suggestValue:()=>'',scores:{STR:15,DEX:14,CON:13,INT:12,WIS:10,CHA:8}}).data.values
        const scores=['STR','DEX','CON','INT','WIS','CHA'].map(stat=>result[stat].value.base+result[stat].value.bonuses.reduce((n,x)=>n+x.value,0))
        const selected=Object.fromEntries(Object.entries(chosen).filter(([,v])=>v).map(([k,v])=>[k,v.id]))
        cases.push({selected,raceVariant,hp:result.hp.current,speed:result.speed.base,scores,defenses:result.defenses||[]})
      }
    }
  }
  console.log(version,cases.length,'base vectors,',Math.max(races.length,classes.length,bg.length),'full drafts')
  return cases
}
await fs.mkdir(output,{recursive:true})
const source=path.join(output,'snapshot.json')
if(process.argv.includes('--refresh')) {
  const data=await snapshot()
  await fs.writeFile(source+'.tmp',JSON.stringify(data))
  await fs.rename(source+'.tmp',source)
}
const sample=JSON.parse(await fs.readFile(source,'utf8'))
const server=await createServer({root,configFile:false,logLevel:'error',resolve:{alias:{'@':path.join(root,'src')}},server:{middlewareMode:true,watch:null}})
try {
  const {buildCharacterData}=await server.ssrLoadModule('/src/features/character-editor/settings/dnd/creation/buildCharacter.js')
  for(const edition of sample.editions)edition.cases=vectors(edition,buildCharacterData)
  await fs.writeFile(path.join(output,'matrix.json'),JSON.stringify(sample))
} finally { await server.close() }
