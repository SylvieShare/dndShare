import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const event={id:48,sessionOwnerUserId:7,actorName:'Аврора',type:'dice_roll',
  action:'Урон волной',createdAt:'2026-12-20T08:30:00Z',
  data:{damageRoll:true,result:{total:7,parts:[{kind:'dice',sides:6,rolls:[5,2]}]},
    savingThrow:{ability:2,dc:13,onSuccess:'half',results:[
      {key:'char:hero',target:{kind:'character',charUuid:'hero',name:'Аделина'},result:{total:12},success:false},
      {key:'npc:72:npc-1',target:{kind:'npc',encounterId:72,npcUid:'npc-1',name:'Страж'},result:{total:13},success:true},
    ]}}}
event.data.source={itemId:813,name:'Печать огня'}
const api=fixtureApi(true,{chronicle:[event],configure:data=>{
  const base=data.items[3]
  data.items.push({...base,id:811,typeId:15,name:'Ожог',data:{}},
    {...base,id:812,typeId:15,name:'Метка жара',data:{}},
    {...base,id:813,typeId:19,name:'Печать огня',data:{status_effects:[
      {key:'light',effect:{id:811},title:'При активации',apply_on:'cast'},
      {key:'burn',effect:{id:811,name:'Старое название'},condition:'Цель в огне',apply_on:'impact'},
      {key:'brand',effect:{id:812},condition:'Цель в огне',apply_on:'any'},
    ]}})
}})
await sheetFixture(api,'impact-condition','impact-condition','ImpactConditionTest')
assert.ok(!api.requests.includes('POST /sessions/table/impacts'))
console.log('Android verified catalogue labels and reset confirmation on effect and target changes')
