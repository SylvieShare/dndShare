import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor,sessions}=await sessionFixture(origin,hero,'npc-impact')
try {
  const gm=await login('guest'),player=await login('owner')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Рубеж',systemId:3,sourceVersionId:3}}))
  const room=sessions+'/'+uuid,board=room+'/encounter',endpoint=room+'/impacts'
  const {chars}=await json(await player.request.get(origin+'/api/chars'))
  const charId=chars.find(c=>c.uuid===hero).id
  assert.equal((await player.request.post(room+'/join',{data:{charId,replaceExisting:false}})).status(),204)
  const encounter=async()=>json(await gm.request.get(board))
  const start=await encounter()
  const npc={uid:'sentry',type:'npc',position:'combat',initiative:11,side:'enemy',tieBreak:1,
    override:{name:'Дозорная',description:'Секрет караула',hp:30,ac:5,redArmor:{body:5,head:7},
      redStats:{INT:6,REF:9,DEX:6,TECH:6,COOL:6,WILL:6,LUCK:6,MOVE:6,BODY:6,EMP:6}},hpCurrent:23,hpTemp:0}
  await json(await gm.request.patch(board,{data:{baseVersion:start.version,mutationId:randomUUID(),
    patches:[{op:'set',path:['combatants'],value:[npc]}]}}))
  assert.equal((await player.request.get(board)).status(),403)
  const guide=await gm.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:3',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  async function visit(name){
    await gm.goto('about:blank')
    const connected=gm.waitForResponse(r=>r.url()===board&&r.ok(),{timeout:20000})
    await gm.goto(origin+'/sessions/'+uuid+'?view=combat',{waitUntil:'domcontentloaded'})
    await connected
    await gm.waitForSelector('canvas')
    await gm.waitForTimeout(2000)
    await shot(gm,name)
  }
  const packets=[],receipts=[]
  await gm.route(endpoint,async route=>{
    packets.push(route.request().postDataJSON())
    const response=await route.fetch()
    if(response.ok()){
      receipts.push(await response.json())
      if(packets.length===1)return route.abort('failed')
    }else console.error('impact rejected',response.status(),await response.text())
    await route.fulfill({response})
  })
  await visit('initial')
  const visibleStats=()=>gm.screenshot({clip:{x:62,y:408,width:302,height:75}})
  const initial=await visibleStats()
  await tap(gm,154,426)
  await shot(gm,'calculator')
  await tap(gm,144,531)
  await tap(gm,78,753)
  await gm.waitForTimeout(1100)
  await shot(gm,'lost')
  assert.equal(packets.length,1)
  assert.equal(packets[0].amount,8)
  const pending=async()=> (await profileRecords(gm)).keys.some(key=>key.endsWith(':impact:'+uuid))
  assert.ok(await pending())
  const after=await encounter()
  const guard=after.data.combatants.find(row=>row.uid===npc.uid)
  assert.equal(guard.hpCurrent,20)
  assert.deepEqual(guard.override.redArmor,{body:4,head:7})
  assert.equal(guard.impactHistory.length,1)
  // A second GM client hits the head and the owner while the first receipt is still outstanding.
  const second=await login('guest')
  const ownerBefore=await json(await player.request.get(actor))
  const live=player.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:22000})
  await player.goto(origin+'/char/'+hero+'?tab=base',{waitUntil:'domcontentloaded'})
  await live
  await player.waitForSelector('canvas')
  await player.waitForTimeout(1700)
  await shot(player,'owner-before')
  const hp=()=>player.screenshot({clip:{x:140,y:187,width:110,height:34}})
  const previousHp=await hp()
  const sync=player.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:16000}).catch(err=>err)
  const other={clientActionId:randomUUID(),amount:9,red:{location:'head',armorMode:'full'},
    targets:[packets[0].targets[0],{target:{kind:'character',charUuid:hero}}]}
  const group=await json(await second.request.post(endpoint,{data:other}))
  const changed=await encounter()
  const current=changed.data.combatants.find(row=>row.uid===npc.uid)
  assert.equal(current.hpCurrent,16)
  assert.deepEqual(current.override.redArmor,{body:4,head:6})
  assert.equal(current.impactHistory.length,2)
  assert.equal(group.event.data.impacts[0].hpLost,4)
  assert.equal(group.event.data.impacts[1].hpLost,18)
  const response=await sync
  if(response instanceof Error)throw response
  const ownerAfter=await response.json()
  await player.waitForTimeout(1200)
  await shot(player,'owner-after')
  const injuredHp=await hp()
  assert.ok(!injuredHp.equals(previousHp),'owner health must change without reopening the sheet')
  assert.equal(ownerAfter.version,ownerBefore.version+1)
  assert.equal(ownerAfter.data.values.health.current,22)
  await visit('pending')
  await tap(gm,120,255)
  await gm.waitForTimeout(1500)
  await shot(gm,'confirmed')
  assert.equal(packets.length,2)
  assert.deepEqual(packets[1],packets[0])
  assert.deepEqual(receipts[1].event,receipts[0].event)
  assert.ok(!await pending())
  assert.deepEqual(await encounter(),changed)
  assert.equal((await json(await player.request.get(actor))).version,ownerAfter.version)
  assert.equal((await player.request.post(endpoint,{data:{...packets[0],clientActionId:randomUUID()}})).status(),403)
  const timeline=async viewer=>(await json(await viewer.request.get(room+'/events'))).events
  const masterEvents=(await timeline(gm)).filter(row=>row.type==='damage_applied')
  assert.equal(masterEvents.length,2)
  assert.equal(masterEvents.find(e=>e.id===group.event.id).data.impacts.length,2)
  // Damage receipts belong to the GM. The player receives the updated sheet, never private encounter details.
  assert.ok(!(await timeline(player)).some(e=>e.type==='damage_applied'))
  const updates=async viewer=>json(await viewer.request.get(room+'/events?after='+group.event.id))
  const masterUpdate=await updates(gm)
  assert.equal(masterUpdate.updates.filter(e=>e.type==='damage_applied').length,2)
  const update=await updates(player)
  assert.ok(!update.updates.some(e=>e.type==='damage_applied'))
  assert.ok(!JSON.stringify(update).includes('sentry'))
  assert.ok(!JSON.stringify(update).includes('Секрет караула'))
  const first=masterEvents.find(row=>row.id===receipts[0].event.id)
  assert.equal(first.data.impacts.length,1)
  const [impact]=first.data.impacts
  assert.equal(impact.red.beforeSP,5)
  assert.equal(impact.red.afterSP,4)
  assert.equal(impact.hpLost,3)
  assert.equal(impact.after.current,20)
  assert.ok(!JSON.stringify(masterEvents).includes('Секрет караула'))
  await visit('restored')
  assert.equal(packets.length,2)
  assert.ok(!initial.equals(await visibleStats()),'master must see the latest HP and armor')
  assert.ok(injuredHp.equals(await hp()),'confirming the first receipt must not change the owner HP')
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
