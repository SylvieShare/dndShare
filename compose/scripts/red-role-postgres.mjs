import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor,sessions}=await sessionFixture(origin,hero,'red-role')
try {
  const page=await login('owner'),master=await login('guest')
  const room='62000000-0000-4000-8000-000000000010',endpoint=actor+'/red-roll'
  const guide=await page.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:3',device:'desktop',revision:59,status:'completed'}})
  assert.equal(guide.status(),204)
  await page.setViewportSize({width:834,height:1350})
  const read=async()=> (await json(await page.request.get(actor))).data.values
  const history=async()=> (await json(await master.request.get(sessions+'/'+room+'/events'))).events
  const pending=async()=> (await profileRecords(page)).keys.some(key=>key.endsWith(':red-roll:'+hero))
  const {uuid:other}=await json(await master.request.post(sessions,{data:{name:'Вторая партия',systemId:3,sourceVersionId:3}}))
  const {chars}=await json(await page.request.get(origin+'/api/chars'))
  const charId=chars.find(c=>c.uuid===hero).id
  async function transfer(from,to){
    const response=await page.request.post(sessions+'/'+to+'/join',{data:{charId,replaceExisting:true,expectedSessionUuid:from}})
    assert.equal(response.status(),204)
  }
  const otherHistory=async()=> (await json(await master.request.get(sessions+'/'+other+'/events'))).events
  const open=async (label,target=room)=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+hero+'?tab=roles'+(target?'&session='+target:''),{waitUntil:'domcontentloaded'})
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    await shot(page,label)
  }
  const packets=[],receipts=[]
  await page.route(endpoint,async route=>{
    packets.push(route.request().postDataJSON())
    const response=await route.fetch()
    if(!response.ok())console.error('RED batch rejected',response.status(),await response.text())
    if(response.ok()){
      receipts.push(await response.json())
      if(packets.length===1)return route.abort()
    }
    await route.fulfill({response})
  })
  // Even a critical failure passes at +13. At −22 even a critical success fails.
  const craft=async modifier=>{
    await tap(page,101,1217)
    for(let i=0;i<Math.abs(modifier);i++){
      await page.mouse.click(modifier>0?643:576,588,{delay:35})
      await page.waitForTimeout(95)
    }
    await shot(page,modifier>0?'success':'failure')
    const before=packets.length
    await tap(page,630,802)
    await page.waitForTimeout(1100)
    assert.equal(packets.length,before+1)
    const packet=packets.at(-1)
    assert.equal(packet.modifier,modifier)
    assert.equal(packet.kind,'manufacture-medicine')
    assert.equal(packet.sessionUuid,room)
    assert.equal(packet.entryUid,'pharma-speedheal')
    assert.equal(packet.dv,13)
  }
  // A transfer while the dialog is open must invalidate it before the player spends money.
  const original=await read()
  await open('implicit',null)
  await tap(page,101,1217)
  await shot(page,'before-transfer')
  const denied=page.waitForResponse(r=>r.url()===sessions+'/'+room&&r.status()===403,{timeout:15000})
  const reloaded=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:15000})
  await transfer(room,other)
  await Promise.all([denied,reloaded])
  await page.waitForTimeout(1000)
  await shot(page,'after-transfer')
  await tap(page,630,802)
  assert.equal(packets.length,0)
  assert.deepEqual(await read(),original)
  assert.ok(!await pending())
  assert.deepEqual(await otherHistory(),[])
  assert.deepEqual(await history(),[])
  assert.deepEqual(errors,['owner 403 /api/sessions/'+room])
  errors.length=0
  await page.goto('about:blank')
  await transfer(other,room)
  await open('initial')
  await craft(13)
  assert.ok(await pending())
  assert.equal(receipts[0].roll.success,true)
  const success=await read()
  assert.equal(success.economy.cashEb,300)
  assert.equal(success.inventory.entries[0].uid,packets[0].actionId)
  assert.equal(success.inventory.entries[0].count,3)
  // A receipt, conversely, must be retrieved from the original campaign.
  await page.goto('about:blank')
  await transfer(room,other)
  await open('pending',other)
  assert.equal(packets.length,1)
  await tap(page,178,178)
  await page.waitForTimeout(1200)
  await shot(page,'receipt')
  assert.deepEqual(packets[1],packets[0])
  assert.deepEqual(receipts[1],receipts[0])
  assert.ok(!await pending())
  assert.deepEqual(await read(),success)
  assert.equal((await history()).length,1)
  assert.deepEqual(await otherHistory(),[])
  await page.goto('about:blank')
  await transfer(other,room)
  await open('another')
  await craft(-22)
  assert.equal(receipts[2].roll.success,false)
  const failure=await read()
  assert.equal(failure.economy.cashEb,100)
  assert.deepEqual(failure.inventory,success.inventory)
  assert.deepEqual(failure.roles,success.roles)
  assert.deepEqual(failure.luck,success.luck)
  await open('finished')
  await tap(page,101,1217)
  assert.equal(packets.length,3)
  assert.deepEqual((await history()).map(e=>e.clientActionId).sort(),[packets[0].actionId,packets[2].actionId].sort())
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-16),errors)
  throw error
} finally { await browser.close() }
