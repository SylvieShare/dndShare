import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'
import {checkRichRoll} from './rich-roll-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,players,shot,tap}=await sessionFixture(origin,hero,'formula')
try {
  const {master,uuid,room,owner,peer}=await players()
  const page=owner.page, events=room+'/events'
  const pending=async()=>{
    const {keys}=await profileRecords(page)
    const hasBody=keys.some(key=>key.endsWith(':formula:'+hero))
    assert.equal(keys.some(key=>key.endsWith(':table-requests')),hasBody)
    return hasBody
  }
  const guide=await master.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  const live=master.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
  await master.goto(origin+'/sessions/'+uuid,{waitUntil:'domcontentloaded'})
  await live
  await master.waitForSelector('canvas')
  const open=async label=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+hero+'?tab=abilities',{waitUntil:'domcontentloaded'})
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    await shot(page,label)
  }
  const packets=[]
  await page.route(events,async route=>{
    if(route.request().method()!=='POST')return route.continue()
    packets.push(route.request().postDataJSON())
    if(packets.length===3)return route.abort()
    const reply=await route.fetch()
    if(packets.length===1 && reply.ok())return route.abort()
    return route.fulfill({response:reply})
  })
  const roll=async label=>{
    await tap(page,313,319)
    await shot(page,label+'-options')
    await tap(page,145,402)
    await tap(page,128,852)
    await shot(page,label+'-details')
    await tap(page,140,551)
    await shot(page,label+'-lost')
    assert.ok(await pending(),'pending receipt')
  }
  await open('initial')
  const notice=()=>page.screenshot({clip:{x:46,y:839,width:275,height:45}})
  const empty=await notice()
  const panel=viewer=>viewer.screenshot({clip:{x:45,y:824,width:278,height:52}})
  await shot(master,'master-ready')
  const baseline=await panel(master), other=await panel(peer.page)
  await roll('first')
  assert.equal(packets.length,1)
  checkRichRoll(packets[0],hero)
  const verify=async viewer=>{
    const rows=(await json(await viewer.request.get(events))).events.filter(e=>e.type==='dice_roll')
    assert.equal(rows.length,1)
    assert.equal(rows[0].clientActionId,packets[0].clientActionId)
    assert.deepEqual(rows[0].data.result,packets[0].data.result)
  }
  await verify(master)
  for(let n=0;n<16 && baseline.equals(await panel(master));n++)await master.waitForTimeout(150)
  await shot(master,'master-result')
  assert.ok(!baseline.equals(await panel(master)),'master receives a live notification')
  assert.ok(other.equals(await panel(peer.page)),'no notification for the other player')
  await open('retry')
  await tap(page,135,242)
  await shot(page,'confirmed')
  const confirmation=await notice()
  assert.ok(!empty.equals(confirmation),'successful replay should be visible')
  assert.deepEqual(packets,[packets[0],packets[0]])
  assert.ok(!await pending())
  await verify(master)
  // sessionEventReadAccess reserves dice history for the master.
  for(const viewer of [peer.page,page]){
    const history=await json(await viewer.request.get(events))
    assert.ok(!history.events.some(e=>e.type==='dice_roll'))
  }
  await open('second')
  await roll('second')
  checkRichRoll(packets[2],hero)
  assert.notEqual(packets[2].clientActionId,packets[0].clientActionId)
  const {chars}=await json(await page.request.get(origin+'/api/chars'))
  const id=chars.find(c=>c.uuid===hero).id
  assert.ok((await master.request.delete(room+'/participants/'+id)).ok())
  await open('revoked')
  assert.ok(await pending())
  const denied=page.waitForResponse(r=>r.url()===events&&r.request().method()==='POST',{timeout:5000})
  await tap(page,135,242)
  assert.equal((await denied).status(),403)
  await shot(page,'denied')
  const rejection=await notice()
  assert.ok(!empty.equals(rejection) && !confirmation.equals(rejection),'show rejection after panel closes')
  assert.deepEqual(packets[3],packets[2])
  assert.ok(!await pending())
  await open('recovered')
  assert.equal(packets.length,4)
  assert.ok(empty.equals(await notice()),'a resolved command must not reopen')
  assert.ok((await json(await page.request.get(origin+'/api/chars'))).chars.some(c=>c.uuid===hero))
  await verify(master)
  assert.deepEqual(errors,['owner 403 /api/sessions/'+uuid+'/events'])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
