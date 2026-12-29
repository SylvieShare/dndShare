import assert from 'node:assert/strict'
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
    await page.waitForTimeout(1400)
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
  const effects=sheet=>sheet.data.values.states?.filter(s=>s.effect_id===801)??[]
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
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.filter(r=>r.startsWith('owner ')).slice(-22),requests.slice(-12),errors)
  throw error
} finally { await browser.close() }
