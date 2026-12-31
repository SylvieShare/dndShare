import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,players,shot,tap}=await sessionFixture(origin,hero,'impact-effects')
try{
  const {master:gm,owner,peer,uuid,room}=await players()
  const guide=await gm.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  const {event}=await json(await gm.request.post(room+'/events',{data:{
    type:'dice_roll',action:'Печать огня',clientActionId:randomUUID(),data:{
      source:{itemId:813,name:'Печать огня'},damageRoll:true,kind:'damage',
      savingThrow:{ability:2,dc:13,onSuccess:'half',results:[]},
      result:{total:8,expression:'1d8',parts:[{kind:'dice',rolls:[8],sides:8,n:1,sum:8}]},
    },
  }}),201)
  const save=(charUuid,total)=>({target:{kind:'character',charUuid},result:{total,parts:[{kind:'dice',sides:20,rolls:[total]}]}})
  await json(await gm.request.post(room+'/events/'+event.id+'/saves',{data:{results:[save(hero,12),save(peer.id,13)]}}))
  const live=gm.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
  await gm.goto(origin+'/sessions/'+uuid+'?view=events')
  await live
  await gm.waitForTimeout(1400)
  await shot(gm,'wave')
  await tap(gm,130,770)
  await gm.waitForTimeout(700)
  await shot(gm,'picker')
  await tap(gm,80,330)
  await tap(gm,80,454)
  await tap(gm,250,592)
  await shot(gm,'options')
  await tap(gm,140,735)
  await shot(gm,'burn')
  await tap(gm,140,629)
  await shot(gm,'confirmed')
  await tap(gm,244,572)
  await shot(gm,'change')
  await tap(gm,120,768)
  await shot(gm,'changed')
  const impacts=room+'/impacts'
  const impactWrites=()=>requests.filter(r=>r.endsWith(' POST /api/sessions/'+uuid+'/impacts'))
  await tap(gm,280,698)
  assert.deepEqual(impactWrites(),[],'Changed effect retained the previous confirmation')
  await tap(gm,132,625)
  await shot(gm,'brand-confirmed')
  const [submitted]=await Promise.all([
    gm.waitForResponse(r=>r.url()===impacts&&r.request().method()==='POST',{timeout:8500}),
    tap(gm,280,698),
  ])
  const packet=submitted.request().postDataJSON()
  assert.equal(packet.effectKey,'brand')
  const receipt=await json(submitted)
  const read=async user=>json(await user.page.request.get(origin+'/api/char/'+user.id))
  const a=await read(owner),b=await read(peer)
  assert.equal(impactWrites().length,1)
  assert.equal(a.data.values.hp.current,13)
  assert.equal(b.data.values.hp.current,21)
  assert.deepEqual(b.data.values.states??[],[])
  const [applied]=a.data.values.states
  assert.equal(a.data.values.states.length,1)
  assert.equal(applied.effect_id,812)
  assert.equal(applied.source.item_id,813)
  assert.equal(applied.source.link_key,'brand')
  assert.deepEqual(applied.duration,{kind:'rounds',value:3})
  const hits=receipt.event.data.impacts
  assert.deepEqual(hits.find(row=>row.key==='char:'+hero).effects.map(e=>e.id),[812])
  assert.deepEqual(hits.find(row=>row.key==='char:'+peer.id).effects??[],[])
  assert.equal((await owner.page.request.post(impacts,{data:packet})).status(),403)
  await json(await gm.request.post(impacts,{data:packet}))
  await gm.waitForTimeout(900)
  await shot(gm,'applied')
  const reconnected=gm.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
  await gm.reload()
  await reconnected
  await gm.waitForTimeout(1200)
  await shot(gm,'restored')
  const history=await json(await gm.request.get(room+'/events'))
  assert.deepEqual(history.events.find(e=>e.id===event.id).data.impacts,hits)
  for(const [user,sheet] of [[owner,a],[peer,b]]){
    const current=await read(user)
    assert.equal(current.version,sheet.version)
    assert.deepEqual(current.data.values.states,sheet.data.values.states)
  }
  assert.deepEqual(errors,[])
  console.log('Conditional effect only applied to the failed save, unchanged after replay')
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
