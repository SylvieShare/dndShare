import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,sessions}=await sessionFixture(origin,hero,'npc-save')
try{
  const gm=await login('guest')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Рубеж',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid,board=room+'/encounter',events=room+'/events'
  const encounter=()=>gm.request.get(board).then(r=>json(r))
  const initial=await encounter()
  const npc={uid:'sentry',type:'npc',position:'combat',initiative:11,side:'enemy',tieBreak:1,
    override:{name:'Дозорная',hp:30,ac:14},hpCurrent:23,hpTemp:3}
  await json(await gm.request.patch(board,{data:{baseVersion:initial.version,mutationId:randomUUID(),
    patches:[{op:'set',path:['combatants'],value:[npc]}]}}))
  const {event}=await json(await gm.request.post(events,{data:{
    type:'dice_roll',action:'Волна',clientActionId:randomUUID(),data:{
      damageRoll:true,kind:'damage',savingThrow:{ability:2,dc:13,onSuccess:'half',results:[]},
      result:{total:11,expression:'2d6',parts:[{kind:'dice',rolls:[5,6],sides:6,n:2,sum:11}]},
    },
  }}),201)
  const guide=await gm.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  async function visit(name){
    const live=gm.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await gm.goto(origin+'/sessions/'+uuid+'?view=events')
    await live
    await gm.waitForTimeout(1400)
    await shot(gm,name)
  }
  await visit('wave')
  await tap(gm,95,440)
  await gm.waitForTimeout(600)
  await shot(gm,'targets')
  await tap(gm,85,470)
  const [save]=await Promise.all([
    gm.waitForResponse(r=>r.url()===events+'/'+event.id+'/saves',{timeout:10000}),
    tap(gm,280,574),
  ])
  const [rolled]=(await json(save)).event.data.savingThrow.results
  assert.equal(rolled.target.npcUid,'sentry')
  assert.equal(rolled.success,rolled.result.total>=13)
  assert.ok(!save.request().postData().includes('snapshot'))
  const outcome=rolled.success?'failure':'success'
  await gm.waitForTimeout(1000)
  await shot(gm,'rolled')
  await tap(gm,rolled.success?238:111,547)
  await gm.waitForTimeout(600)
  await shot(gm,'manual')
  const impacts=room+'/impacts'
  const [response]=await Promise.all([
    gm.waitForResponse(r=>r.url()===impacts&&r.request().method()==='POST',{timeout:8500}),
    tap(gm,250,569),
  ])
  const packet=response.request().postDataJSON()
  assert.equal(packet.eventId,event.id)
  assert.equal(packet.targets.length,1)
  assert.equal(packet.targets[0].outcome,outcome)
  const receipt=await json(response)
  const [hit]=receipt.event.data.impacts
  const damage=rolled.success?11:5
  assert.equal(hit.absorbed,3)
  assert.equal(hit.hpLost,damage-3)
  assert.equal(hit.after.current,23-damage+3)
  assert.equal(hit.after.temp,0)
  assert.equal(hit.outcome,outcome)
  await gm.waitForTimeout(900)
  await shot(gm,'applied')
  await visit('reopened')
  const persisted=(await json(await gm.request.get(events))).events.find(e=>e.id===event.id)
  assert.deepEqual(persisted.data.savingThrow.results,[rolled])
  assert.deepEqual(persisted.data.impacts,[hit])
  const replay=await json(await gm.request.post(impacts,{data:packet}))
  assert.deepEqual(replay.event.data.impacts,[hit])
  assert.equal((await gm.request.post(impacts,{data:{...packet,clientActionId:randomUUID()}})).status(),400)
  const boardAfter=await encounter()
  const actor=boardAfter.data.combatants.find(row=>row.uid===npc.uid)
  assert.equal(actor.hpCurrent,hit.after.current)
  assert.equal(actor.hpTemp,0)
  assert.equal(actor.impactHistory.length,1)
  assert.equal(requests.filter(r=>r.endsWith('/d20')).length,1)
  assert.equal(requests.filter(r=>r.endsWith('/saves')).length,1)
  assert.equal(requests.filter(r=>r.endsWith('/impacts')).length,1)
  assert.deepEqual(errors,[])
  console.log('Manual outcome',rolled.result.total,outcome,hit.after.current)
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
