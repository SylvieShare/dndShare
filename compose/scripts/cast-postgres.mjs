import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {profileRecords} from './profile-boundary-smoke.mjs'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,players,shot,tap}=await sessionFixture(origin,hero,'cast')
try {
  const {master,uuid,room,owner,peer}=await players()
  const page=owner.page, endpoint=actor+'/spell-cast'
  const read=async()=>json(await page.request.get(actor))
  const original=await read()
  async function book(label){
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/concentration'&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+hero+'?tab=spells&session='+uuid,{waitUntil:'domcontentloaded'})
    await ready
    await page.waitForTimeout(2500)
    await shot(page,label)
  }
  await book('initial')
  await tap(page,115,723)
  await shot(page,'menu')
  const roster=page.waitForResponse(r=>r.url()===room&&r.ok(),{timeout:10000})
  await tap(page,126,552)
  await roster
  await page.waitForTimeout(650)
  await shot(page,'targets')
  const packets=[],receipts=[]
  await page.route(endpoint,async route=>{
    packets.push(route.request().postData())
    const response=await route.fetch()
    if(!response.ok()) console.error('cast failed',response.status(),await response.text())
    else {
      receipts.push(await response.json())
      if(packets.length===1)return route.abort('failed')
    }
    await route.fulfill({response})
  })
  await tap(page,114,696)
  await tap(page,342,753)
  await tap(page,114,812)
  await shot(page,'selected')
  await tap(page,312,884)
  await page.waitForTimeout(1000)
  await shot(page,'lost')
  assert.equal(packets.length,1)
  const packet=JSON.parse(packets[0])
  assert.deepEqual(packet.targets,['self',peer.id])
  assert.equal(packet.dmCount,1)
  assert.equal(packet.sessionUuid,uuid)
  assert.equal(packet.spendSlot,true)
  assert.equal(packet.version,original.version)
  const spent=await read()
  assert.equal(spent.data.values.spells.slot_pools.long_rest[0].used,2)
  await book('retry')
  await tap(page,329,172)
  await page.waitForTimeout(1200)
  await shot(page,'replayed')
  assert.deepEqual(packets,[packets[0],packets[0]])
  assert.equal(receipts.length,2)
  assert.deepEqual(receipts[1],receipts[0])
  assert.deepEqual(await read(),spent)
  // Discard the receipt and all in-memory UI state. The live book must recover
  // pending targets from the private transfer list without opening the journal.
  let polls=0
  page.on('request',r=>{if(r.url()===actor+'/item-transfers')polls++})
  await book('restored')
  // An unchanged response must schedule the next poll even on a fast loopback network.
  for(let n=0;n<2;n++) {
    const next=await page.waitForResponse(r=>r.url()===actor+'/item-transfers'&&r.ok(),{timeout:10000})
    assert.equal((await next.json()).transfers.length,2)
  }
  const rows=()=>page.screenshot({clip:{x:24,y:438,width:337,height:81}})
  const single=await rows()
  await tap(peer.page,302,41)
  await shot(peer.page,'incoming')
  await tap(peer.page,115,187)
  await shot(peer.page,'offer')
  const guide=await master.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  await master.goto(room.replace('/api/','/')+'?view=events')
  await master.waitForSelector('canvas')
  await master.waitForTimeout(2200)
  await shot(master,'history')
  const offers=receipts[0].transfers
  assert.equal(offers.length,2)
  const dm=offers.find(t=>t.addressedToDm)
  const direct=offers.find(t=>t.recipientCharUuid===peer.id)
  assert.ok(dm && direct)
  const decision=master.waitForResponse(r=>r.request().method()==='POST'&&r.url()===room+'/events/'+dm.eventId+'/application',{timeout:6500})
  await tap(master,235,653)
  await shot(master,'decline')
  const declined=await decision
  assert.ok(declined.ok())
  assert.equal(declined.request().postDataJSON().decision,'reject')
  const peerActor=origin+'/api/char/'+peer.id
  const updated=page.waitForResponse(async r=>{
    if(r.url()!==actor+'/concentration'||!r.ok()||r.request().method()!=='GET')return false
    return (await r.json()).concentration?.effects?.length===2
  },{timeout:15000})
  const received=peer.page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===peerActor+'/item-transfers/'+direct.id+'/resolve')
  await tap(peer.page,119,436)
  const accepted=await received
  assert.ok(accepted.ok())
  assert.equal(accepted.request().postDataJSON().decision,'accept')
  await shot(peer.page,'accepted')
  const peerSheet=async()=>json(await peer.page.request.get(peerActor))
  const effects=sheet=>sheet.data.values.states?.filter(s=>s.effect_id===801 && s.source?.concentration_id)??[]
  const potion=sheet=>sheet.data.values.states.find(s=>s.uid==='potion-cover')
  const baseline=potion(await peerSheet())
  assert.equal(baseline.source.kind,'potion')
  assert.equal(effects(await peerSheet()).length,1)
  assert.equal(effects(await read()).length,1)
  const focus=async()=> (await json(await page.request.get(actor+'/concentration'))).concentration
  const graph=await focus()
  assert.deepEqual(graph.effects.map(e=>e.target.name).sort(),['peer','Аделина'])
  await updated
  await page.waitForTimeout(900)
  assert.ok(!single.equals(await rows()),'the open spellbook must show the second target')
  await shot(page,'linked')
  const settled=polls
  await page.waitForTimeout(5700)
  assert.equal(polls,settled,'stop polling when both decisions are final')
  await shot(master,'decisions')
  await tap(page,308,344)
  await shot(page,'end')
  const cleared=page.waitForResponse(async r=>{
    if(r.url()!==actor+'/concentration'||!r.ok()||r.request().method()!=='GET')return false
    return (await r.json()).concentration===null
  },{timeout:12000})
  const ended=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===actor+'/concentration',{timeout:6000})
  await tap(page,270,505)
  const stop=await ended
  assert.ok(stop.ok())
  assert.equal(stop.request().postDataJSON().endId,graph.id)
  await cleared
  await page.waitForTimeout(1000)
  assert.equal(await focus(),null)
  assert.equal(effects(await peerSheet()).length,0)
  assert.equal(effects(await read()).length,0)
  const history=await json(await master.request.get(room+'/events'))
  assert.equal(history.events.filter(e=>e.type==='spell_used').length,1)
  assert.deepEqual(history.events.filter(e=>e.type==='item_transfer').map(e=>e.data.status).sort(),['accepted','rejected'])
  await shot(page,'finished')
  assert.deepEqual(potion(await peerSheet()),baseline)

  // Prepare an accepted request and an unanswered one, then replace the same spell via the book.
  const second=await json(await page.request.post(endpoint,{data:{...packet,
    version:(await read()).version,clientActionId:randomUUID()}}))
  const offer=second.transfers.find(t=>t.recipientCharUuid===peer.id)
  const unanswered=second.transfers.find(t=>t.addressedToDm)
  assert.ok(offer && unanswered)
  const accept=await peer.page.request.post(peerActor+'/item-transfers/'+offer.id+'/resolve',{data:{decision:'accept'}})
  assert.ok(accept.ok())
  const prior=await focus()
  assert.equal(prior.effects.length,2)
  assert.equal(effects(await peerSheet())[0].source.concentration_id,prior.id)
  await book('before-replacement')
  await page.mouse.move(124,610)
  await page.mouse.wheel(0,1200)
  await page.waitForTimeout(1000)
  await shot(page,'repeat-list')
  await tap(page,114,725)
  await shot(page,'repeat-menu')
  const loaded=page.waitForResponse(r=>r.url()===room&&r.ok(),{timeout:8000})
  await tap(page,126,552)
  await loaded
  await page.waitForTimeout(650)
  await shot(page,'repeat-targets')
  await tap(page,108,699)
  // Wait for client reconciliation as well as the POST. Reloading at the response
  // headers intentionally leaves a pending command and exercises a different flow.
  const synced=page.waitForResponse(async r=>{
    if(r.url()!==actor+'/concentration'||!r.ok()||r.request().method()!=='GET')return false
    const graph=(await r.json()).concentration
    return graph && graph.id!==prior.id && graph.effects.length===1
  },{timeout:15000})
  const replace=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===endpoint,{timeout:8000})
  await tap(page,311,882)
  const result=await replace
  assert.ok(result.ok())
  assert.deepEqual(result.request().postDataJSON().targets,['self'])
  assert.equal(result.request().postDataJSON().dmCount,0)
  await synced
  assert.ok(!(await profileRecords(page)).keys.some(key=>key.endsWith(':spell-action:'+hero)))
  const renewed=await focus()
  assert.notEqual(renewed.id,prior.id)
  assert.equal(renewed.effects.length,1)
  assert.equal(effects(await read())[0].source.concentration_id,renewed.id)
  assert.deepEqual((await peerSheet()).data.values.states,[baseline])
  const latest=(await json(await master.request.get(room+'/events'))).events
  assert.equal(latest.find(row=>row.id===unanswered.eventId).data.status,'rejected')
  assert.equal(latest.find(row=>row.id===offer.eventId).data.status,'accepted')
  assert.equal((await read()).data.values.spells.slot_pools.long_rest[0].used,4)
  await book('renewed')
  await tap(page,150,464)
  await page.waitForURL(/handbook\/item\/801\?sourceVersionId=1/,{timeout:6000})
  await page.waitForTimeout(900)
  await shot(page,'effect-reference')
  assert.match(page.url(),/handbook\/item\/801\?sourceVersionId=1/)
  await book('return')
  await tap(page,308,344)
  const unloaded=page.waitForResponse(async r=>r.url()===actor+'/concentration'&&r.request().method()==='GET'&&
    r.ok()&&(await r.json()).concentration===null,{timeout:15000})
  const finish=page.waitForResponse(r=>r.url()===actor+'/concentration'&&r.request().method()==='POST')
  await tap(page,270,505)
  const final=await finish
  assert.ok(final.ok())
  assert.equal(final.request().postDataJSON().endId,renewed.id)
  await unloaded
  assert.equal(await focus(),null)
  assert.deepEqual((await peerSheet()).data.values.states,[baseline])
  await page.waitForTimeout(1000)
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.filter(r=>r.startsWith('owner ')).slice(-22),requests.slice(-12),errors)
  throw error
} finally { await browser.close() }
