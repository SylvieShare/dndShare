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
const api=fixtureApi(true,{chronicle:[event]})
await sheetFixture(api,'area-targets','area-targets','AreaTargetsTest')
assert.ok(api.requests.includes('GET /sessions/table/save-targets'))
assert.ok(!api.requests.includes('POST /sessions/table/impacts'))
console.log('Android showed full and half damage before selecting any targets')

const manual=structuredClone(event)
const [npc]=manual.data.savingThrow.results.splice(1,1)
manual.data.savingThrow.results=[npc]
manual.data.impacts=[{key:npc.key,target:npc.target,outcome:'failure',absorbed:3,total:7,hpLost:4,
  before:{current:12,max:12,temp:3},after:{current:8,max:12,temp:0}}]
const resolved=fixtureApi(true,{chronicle:[manual]})
await sheetFixture(resolved,'manual-outcome','manual-outcome','ManualOutcomeTest')
assert.ok(!resolved.requests.includes('POST /sessions/table/impacts'))
console.log('Android distinguished the NPC roll from the manual outcome and showed absorbed damage')
