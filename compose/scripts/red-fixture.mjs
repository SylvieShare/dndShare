import {readFileSync, mkdirSync} from 'node:fs'
import {execFileSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'

// Same keys and facts as the server importer. IDs belong only to this fixture.
export function redFixture(){
  const core=JSON.parse(readFileSync(new URL('../../internal/cyberpunkred/core.json',import.meta.url)))
  const types=new Map(Object.keys(core.groups).sort().map((key,i)=>[key,20000+i]))
  return core.items.map(({key,category,name,nameEn,kind,summary,page,facts},i)=>({
    id:i+1,typeId:types.get(category),name,nameEn,deleted:false,hidden:false,
    iconImageUrl:null,coverImageUrl:null,
    compatibility:[{sourceVersionId:4,version:'RED',status:'native',note:''}],
    data:{red_key:key,red_kind:kind,red_revision:core.revision,facts,
      description:summary+' Cyberpunk RED, стр. '+page+'.'}
  }))
}

let engine
export function projectedRedStats({stats,humanity,health,inventory,cyberware},catalogue){
  if(!engine){
    const cwd=fileURLToPath(new URL('../',import.meta.url))
    mkdirSync(new URL('../build/smoke/',import.meta.url),{recursive:true})
    const binary=fileURLToPath(new URL('../build/smoke/red-engine.exe',import.meta.url))
    execFileSync('go',['build','-o',binary,'./engine/cli'],{cwd})
    engine=binary
  }
  const keys=new Set()
  const rows=list=>(list??[]).map(({key,uid,disabled,equipped,parentUid,phase,active,enabledBonuses,bonuses})=>{
    keys.add(key)
    return {key,uid,disabled,equipped,parentUid,phase,active,enabledBonuses,bonuses}
  })
  const values={stats,humanity:{current:humanity.current},
    health:{current:health.current,injuries:rows(health.injuries),conditions:rows(health.conditions)},
    inventory:{entries:rows(inventory.entries)},cyberware:{installations:rows(cyberware.installations)}}
  const facts={}
  for(const {data} of catalogue)if(keys.has(data.red_key))facts[data.red_key]=data.facts
  const input=JSON.stringify({version:1,system:'CYBERPUNK_RED',values,red:{facts}})
  const result=JSON.parse(execFileSync(engine,[],{input}))
  if(!result.red || Object.keys(result.red.stats).length!==10)throw Error('RED projection failed: '+JSON.stringify(result))
  return result.red.stats
}

export const normalizeRedDocument=doc=>{
  // Only random instance ids differ. Preserve each reference to an existing id.
  const ids=new Map()
  return JSON.parse(JSON.stringify(doc).replace(/[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}/gi,uid=>{
    if(!ids.has(uid))ids.set(uid,'#'+ids.size)
    return ids.get(uid)
  }))
}
