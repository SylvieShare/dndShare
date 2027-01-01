// Freeze the two pure Vue selection functions before retiring that client.
// Only the optional exporter needs Vue. The Kotlin replay uses the checked-in vectors.
import {readFileSync,writeFileSync} from 'node:fs'
import {gunzipSync} from 'node:zlib'
import assert from 'node:assert/strict'
import {originChildren} from '../../frontend/src/shared/lib/dndItemTypes.js'
import {featuresForBinding} from '../../frontend/src/features/character-editor/settings/dnd/creation/progression.js'

const matrix=JSON.parse(gunzipSync(readFileSync(new URL('./wizard-v1.json.gz',import.meta.url))))
const vectors=[]
for(const {items,version} of matrix.editions){
  for(const race of [true,false]){
    const parents=items.filter(i=>i.typeId===(race?8:9))
    const children=items.filter(i=>i.typeId===(race?16:17))
    const pool=items.filter(i=>i.typeId===(race?3:4))
    for(const parent of parents){
      const branches=originChildren(parent,children,race?'subraces':'subclasses')
      for(const branch of [null,...branches]){
        const binding=race?{raceId:parent.id,subraceId:branch?.id}:{classId:parent.id,subclassId:branch?.id}
        const levels=[]
        for(let level=1;level<=20;level++){
          const ids=featuresForBinding(pool,binding,level).map(i=>i.id)
          if(!levels.length||JSON.stringify(ids)!==JSON.stringify(levels.at(-1)[1]))levels.push([level,ids])
        }
        vectors.push({version,parent:parent.id,child:branch?.id??null,levels})
      }
    }
  }
}
const target=new URL('./wizard-origins.json',import.meta.url)
const contents='[\n'+vectors.map(row=>JSON.stringify(row)).join(',\n')+'\n]\n'
if(process.argv.includes('--write'))writeFileSync(target,contents)
else assert.deepEqual(JSON.parse(readFileSync(target)),vectors)
console.log(vectors.length+' profiles, '+vectors.length*20+' ordered feature lists')
