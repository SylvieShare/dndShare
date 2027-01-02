import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const core=JSON.parse(readFileSync(new URL('../../internal/cyberpunkred/core.json',import.meta.url)))
const types=['weapon-bow','ammo-arrow-basic','ammo-arrow-sleep']
const options={armorMode:'ignore',location:'body',ablation:0}
const title='Эффект · Лук'
const event={id:9904,sessionUuid:'table',sessionOwnerUserId:7,authorUserId:8,actorName:'Астра',
  type:'dice_roll',action:title,createdAt:'2026-12-15T10:01:00Z',visibility:'public',data:{
    system:'cyberpunk-red',kind:'damage',damageRoll:true,title,redDamage:options,
    result:{total:0,expression:'0',parts:[{kind:'flat',value:0}]},
    red:{total:0,dice:[],expression:'0',effect:'Отдельная проверка цели.',damageOptions:options},
  }}
const api=fixtureApi(true,{chronicle:[event],recordSheetEvents:true,configure(data){
  Object.assign(data.party.session,{systemName:'Cyberpunk',sourceVersionId:4})
  data.runner.data.values.inventory.entries=[
    {uid:'bow',key:types[0],count:1,equipped:true,loaded:1,ammoUid:'basic',
      lastAttack:{mode:'single',total:18,ammoKey:types[2],damageResolved:false}},
    {uid:'basic',key:types[1],count:2},{uid:'sleep',key:types[2],count:3},
  ]
  data.extraRedItems=types.map((key,i)=>{
    const row=core.items.find(item=>item.key===key)
    return {id:1200+i,typeId:20,name:row.name,data:{red_key:key,red_kind:row.kind,facts:row.facts}}
  })
}})
await sheetFixture(api,'red-special-ammo','red-special-ammo','RedSpecialAmmoTest')
assert.ok(!api.requests.some(request=>request.startsWith('POST ')&&
  (request.endsWith('/impacts')||request.endsWith('/red-roll'))))
console.log('Android verified the last attack ammunition and separate manual resolution')
