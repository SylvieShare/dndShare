import fs from 'node:fs'
import path from 'node:path'
import {fileURLToPath,pathToFileURL} from 'node:url'
import assert from 'node:assert/strict'
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../..')
const frontend=path.join(root,'frontend')
const {createServer}=await import(pathToFileURL(path.join(frontend,'node_modules/vite/dist/node/index.js')).href)
const server=await createServer({
  root:frontend,configFile:false,envFile:false,appType:'custom',logLevel:'error',
  cacheDir:path.join(root,'compose/build/vite-compare'),
  optimizeDeps:{noDiscovery:true,include:[]},
  server:{middlewareMode:true,hmr:false,watch:null},
  resolve:{alias:{'@':path.join(frontend,'src')}}
})
try{
  const area='/src/features/character-editor/'
  const rest=await server.ssrLoadModule(area+'blocks/dnd/lib/rest.js')
  const dawn=await server.ssrLoadModule(area+'lib/dawnResources.js')
  const resource=await server.ssrLoadModule(area+'lib/characterResources.js')
  const visible=await server.ssrLoadModule(area+'lib/resourceVisibility.js')
  const records=JSON.parse(fs.readFileSync(path.join(root,'compose/rules/build/test-rest/client.json'),'utf8'))
  assert.equal(records.length,4)
  for(const entry of records){
    const original=structuredClone(entry.values)
    const items=new Map(entry.items.map(row=>[String(row.id),row]))
    let values=structuredClone(original)
    if(entry.kind==='short'){
      for(const row of entry.rolls)values.hp=rest.spendHitDie(values.hp,row.amount,row.die)
      values.spells=rest.shortRestSpells(values.spells)
      Object.assign(values,resource.restoreCharacterResources(values,items,'short').patch)
    }else if(entry.kind==='long'){
      values.hp=rest.longRestHp(values.hp,null,entry.edition)
      values.spells=rest.longRestSpells(values.spells)
      Object.assign(values,resource.restoreCharacterResources(values,items,'long').patch)
    }else {
      assert.equal(entry.kind,'dawn')
      const outcome=dawn.restoreDawnResources(values,items,()=>({total:3}))
      assert.equal(outcome.error,'')
      Object.assign(values,outcome.patch)
    }
    assert.deepEqual(values,entry.after,entry.kind+' '+entry.edition)
    const pools=resource.collectCharacterResources(values,items)
    assert.deepEqual(pools.map(p=>[p.key,p.color_point,p.value,p.total,visible.resourceVisibleHere(p,values)]),entry.resources)
    assert.deepEqual(original,entry.values)
  }
  console.log('Vue and Kotlin agree on short rest, both editions of long rest, dawn and resource display')
}finally{await server.close()}
