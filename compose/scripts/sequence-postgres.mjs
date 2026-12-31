import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,players,shot,tap}=await sessionFixture(origin,hero,'sequence')
try{
  const {master:gm,owner,peer,uuid,room}=await players()
  const guide=await gm.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  const events=room+'/events'
  const {event}=await json(await owner.page.request.post(events,{data:{
    type:'dice_roll',action:'Ледяные лучи',clientActionId:randomUUID(),actorCharUuid:hero,
    data:{attackRoll:true,sequence:{revision:0,projectile:1,instances:2,attackBonus:4,
      chain:{unique:'target',trigger:'none'},range:60,damageExpression:'1d6',criticalExpression:'2d6',
      hits:[{status:'target',attack:{total:19,parts:[{kind:'dice',sides:20,rolls:[15]}]}}]}},
  }}),201)
  const step=events+'/'+event.id+'/sequence'
  const open=async name=>{
    const connected=gm.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await gm.goto(origin+'/sessions/'+uuid+'?view=events')
    await connected
    await gm.waitForTimeout(1700)
    await shot(gm,name)
  }
  await open('initial')
  await tap(gm,95,428)
  await shot(gm,'targets')
  const send=async(url,x,y)=>{
    const [reply]=await Promise.all([
      gm.waitForResponse(r=>r.url()===url&&r.request().method()==='POST',{timeout:9000}),
      tap(gm,x,y),
    ])
    const {event:updated}=await json(reply)
    assert.equal(updated.id,event.id)
    return {body:reply.request().postDataJSON(),cast:updated.data.sequence}
  }
  await tap(gm,85,430)
  const target=await send(step,270,599)
  assert.deepEqual(target.body.target,{kind:'character',charUuid:hero})
  assert.equal(target.cast.revision,1)
  await shot(gm,'attack')
  const actor=origin+'/api/char/'+hero
  const read=async()=>json(await owner.page.request.get(actor))
  const original=await read()
  const other=()=>peer.page.request.get(origin+'/api/char/'+peer.id).then(r=>json(r))
  const untouched=await other()
  const pretend={action:'hit',revision:1,clientActionId:randomUUID()}
  assert.equal((await owner.page.request.post(step,{data:pretend})).status(),404)
  let hit,previous
  await gm.route(step,async route=>{
    hit=route.request().postDataJSON()
    previous=(await json(await route.fetch())).event.data.sequence
    await route.abort('failed')
  },{times:1})
  await tap(gm,140,487)
  await gm.waitForTimeout(1000)
  assert.equal(hit.action,'hit')
  assert.equal(previous.revision,2)
  await shot(gm,'lost')
  await open('resume')
  const retry=await send(step,126,199)
  assert.deepEqual(retry.body,hit)
  assert.deepEqual(retry.cast,previous)
  await shot(gm,'ready')
  const projectile=await send(step,149,516)
  assert.equal(projectile.body.action,'projectile')
  assert.equal(projectile.cast.projectile,2)
  await shot(gm,'next')
  await tap(gm,110,548)
  await shot(gm,'second-targets')
  const writes=()=>requests.filter(r=>r.endsWith(' POST /api/sessions/'+uuid+'/events/'+event.id+'/sequence')).length
  const checkpoint=writes()
  await tap(gm,81,480)
  await tap(gm,245,660)
  assert.equal(writes(),checkpoint)
  await tap(gm,212,340)
  await tap(gm,85,580)
  const second=await send(step,245,660)
  assert.deepEqual(second.body.target,{kind:'character',charUuid:peer.id})
  assert.equal(second.body.mode,'advantage')
  assert.equal(second.cast.revision,4)
  assert.deepEqual(second.cast.hits[0],previous.hits[0])
  await shot(gm,'second-attack')
  await tap(gm,111,462)
  await shot(gm,'first-apply')
  const impacts=room+'/impacts'
  const wrong={eventId:event.id,clientActionId:randomUUID(),sequenceIndex:0,
    targets:[{target:{kind:'character',charUuid:peer.id}}]}
  assert.equal((await gm.request.post(impacts,{data:wrong})).status(),400)
  const intended={...wrong,targets:[{target:{kind:'character',charUuid:hero}}]}
  assert.equal((await peer.page.request.post(impacts,{data:intended})).status(),403)
  assert.equal((await read()).version,original.version)
  let applied,receipt
  await gm.route(impacts,async route=>{
    applied=route.request().postDataJSON()
    receipt=(await json(await route.fetch())).event.data.sequence
    await route.abort('failed')
  },{times:1})
  await tap(gm,270,525)
  await gm.waitForTimeout(1000)
  assert.deepEqual(applied.targets,intended.targets)
  assert.equal(applied.sequenceIndex,0)
  await open('impact-resume')
  const replay=await send(impacts,126,199)
  assert.deepEqual(replay.body,applied)
  assert.deepEqual(replay.cast,receipt)
  const first=receipt.hits[0]
  assert.deepEqual(first.result,previous.hits[0].result)
  assert.equal(first.impacts.length,1)
  assert.equal(first.impacts[0].hpLost,first.result.total)
  assert.deepEqual(receipt.hits[1],second.cast.hits[1])
  const final=await read()
  assert.equal(final.version,original.version+1)
  assert.equal(final.data.values.hp.current,original.data.values.hp.current-first.result.total)
  await shot(gm,'impact-confirmed')
  const miss=await send(step,81,765)
  assert.equal(miss.body.action,'miss')
  assert.equal(miss.cast.hits[1].status,'miss')
  assert.deepEqual(miss.cast.hits[0],first)
  await shot(gm,'miss')
  await tap(gm,96,682)
  const finish=await send(step,268,503)
  assert.equal(finish.body.action,'finish')
  assert.equal(finish.cast.finished,true)
  assert.equal(finish.cast.revision,miss.cast.revision+1)
  await open('finished')
  const history=await json(await gm.request.get(events))
  const stored=history.events.find(e=>e.id===event.id).data.sequence
  assert.deepEqual(stored,finish.cast)
  assert.deepEqual(stored.hits,[first,miss.cast.hits[1]])
  assert.equal((await gm.request.post(impacts,{data:{...applied,clientActionId:randomUUID()}})).status(),400)
  assert.equal((await read()).version,final.version)
  assert.deepEqual(await other(),untouched)
  assert.deepEqual(errors,[])
  console.log('Two projectiles and both lost responses verified',stored.revision)
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
