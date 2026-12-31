import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,players,shot,tap,actor}=await sessionFixture(origin,hero,'sequence-sheet')
try{
  const {master:gm,owner,peer,uuid,room}=await players()
  const page=owner.page
  const visit=async(path,label)=>{
    const live=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await page.goto(origin+path)
    await live
    await page.waitForTimeout(1700)
    await shot(page,label)
  }
  const badge=()=>page.screenshot({clip:{x:299,y:21,width:24,height:22}})
  const events=room+'/events'
  const history=async()=>json(await gm.request.get(events))
  async function roll(){
    await visit('/char/'+hero+'?tab=spells&session='+uuid,'spells')
    const emptyBadge=await badge()
    await tap(page,114,830)
    await shot(page,'attack')
    await tap(page,128,814)
    await shot(page,'upcast')
    const [response]=await Promise.all([
      page.waitForResponse(r=>r.url()===actor+'/dice-roll'&&r.request().method()==='POST',{timeout:8500}),
      tap(page,330,884),
    ])
    const attack=await json(response)
    const event=(await history()).events.find(e=>e.id===attack.eventId)
    assert.ok(event,'Missing sequence in sheet roll')
    assert.equal(attack.eventId,event.id)
    const sequence=event.data.sequence
    assert.equal(sequence.instances,3)
    assert.equal(sequence.castLevel,2)
    assert.equal(sequence.projectile,1)
    assert.equal(sequence.hits[0].status,'target')
    const step=events+'/'+event.id+'/sequence'
    const advance=async (action,revision,extra={})=>{
      const data={action,revision,...extra,clientActionId:randomUUID()}
      return (await json(await gm.request.post(step,{data}))).event.data.sequence
    }
    const selected=await advance('target',sequence.revision,{target:{kind:'character',charUuid:peer.id},mode:'normal'})
    const chain=await advance('hit',selected.revision)
    return {chain,event,step,emptyBadge}
  }
  // Ten identical table results legitimately auto-select one type. In that case
  // start a fresh cast so the manual choice is still tested on the first hit.
  let attempt=await roll()
  for(let n=0;n<3 && attempt.chain.hits[0].status==='ready';n++){
    const auto=attempt.chain.hits[0]
    assert.equal(auto.choices.length,1)
    assert.equal(auto.damageType.id,auto.choices[0].id)
    attempt=await roll()
  }
  const {chain,event,step}=attempt
  const last=chain.hits.at(-1)
  assert.equal(last.status,'choice')
  assert.equal(last.choices.length,2)
  const authorEvents=await json(await page.request.get(events))
  const visible=authorEvents.events.find(row=>row.id===event.id)
  assert.ok(visible,'Spell author cannot see the choices in the chronicle')
  const guide=await page.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-player',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  await page.waitForTimeout(2400)
  await shot(page,'prompt')
  assert.ok(!attempt.emptyBadge.equals(await badge()),'No pending choice badge')
  await tap(page,162,846)
  await page.waitForTimeout(1500)
  await shot(page,'choose')
  assert.ok(page.url().endsWith('/sessions/'+uuid+'?view=events&event='+event.id),page.url())
  const publicHit=visible.data.sequence.hits.at(-1)
  assert.deepEqual(publicHit.choices,last.choices)
  assert.deepEqual(publicHit.target,{name:'Цель мастера'})
  assert.equal(visible.data.sequence.requests,undefined)
  const hidden=async()=>{
    const page=await json(await peer.page.request.get(events))
    assert.ok(!page.events.some(e=>e.id===event.id))
    const {updates}=await json(await peer.page.request.get(events+'?after='+event.id))
    assert.ok(!(updates??[]).some(e=>e.id===event.id))
  }
  await hidden()
  const data={action:'type',revision:chain.revision,clientActionId:randomUUID(),typeId:last.choices[0].id}
  assert.equal((await peer.page.request.post(step,{data})).status(),404)
  const [picked]=await Promise.all([
    page.waitForResponse(r=>r.url()===step&&r.request().method()==='POST',{timeout:8500}),
    tap(page,92,535),
  ])
  const body=picked.request().postDataJSON()
  assert.equal(body.action,'type')
  assert.equal(body.typeId,data.typeId)
  const result=await json(picked)
  assert.deepEqual(result.event.data.sequence.requests,{[body.clientActionId]:true})
  assert.deepEqual(result.event.data.sequence.hits.at(-1).target,publicHit.target)
  await shot(page,'selected')
  const replay=await json(await page.request.post(step,{data:body}))
  assert.deepEqual(replay,result)
  const confirmed=(await history()).events.find(e=>e.id===event.id).data.sequence
  assert.equal(confirmed.revision,chain.revision+1)
  assert.equal(confirmed.hits.at(-1).damageType.id,body.typeId)
  assert.equal(confirmed.hits.at(-1).target.charUuid,last.target.charUuid)
  const updated=await json(await page.request.get(events+'?after='+event.id))
  const changed=updated.updates.find(row=>row.id===event.id).data.sequence
  assert.equal(changed.hits[0].damageType.id,body.typeId)
  assert.equal(changed.requests,undefined)
  assert.deepEqual(changed.hits[0].target,publicHit.target)
  await hidden()
  await visit('/char/'+hero+'?tab=spells&session='+uuid,'after-choice')
  assert.ok(attempt.emptyBadge.equals(await badge()),'Choice badge survived resolution')
  assert.deepEqual(errors,[])
  console.log('Sheet cast, author choice, replay and private targets verified')
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
