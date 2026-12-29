import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor,sessions}=await sessionFixture(origin,hero,'red-weapon')
try {
  const page=await login('owner'),master=await login('guest')
  const room='62000000-0000-4000-8000-000000000010'
  const endpoint=actor+'/red-roll'
  const read=async()=> (await json(await page.request.get(actor))).data.values.inventory.entries
  const history=async()=> (await json(await master.request.get(sessions+'/'+room+'/events'))).events
  const pending=async()=> (await profileRecords(page)).keys.some(key=>key.endsWith(':red-roll:'+hero))
  const open=async label=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+hero+'?tab=inventory&session='+room,{waitUntil:'domcontentloaded'})
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    await shot(page,label)
  }
  const packets=[],receipts=[]
  await page.route(endpoint,async route=>{
    const packet=route.request().postDataJSON()
    packets.push(packet)
    const result=await route.fetch()
    if(result.ok()){
      receipts.push(await result.json())
      if(packets.length===1)return route.abort()
    }
    await route.fulfill({response:result})
  })
  await open('initial')
  await tap(page,225,546)
  await shot(page,'ammo')
  const reloaded=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:8500})
  await tap(page,150,503)
  assert.ok((await reloaded).ok())
  const [gun,stock,ap]=await read()
  assert.equal(gun.loaded,25)
  assert.equal(gun.ammoUid,'ap')
  assert.equal(stock.count,10)
  assert.equal(ap.count,5)
  await page.waitForTimeout(900)
  await tap(page,60,545)
  await tap(page,250,294)
  await tap(page,120,500)
  await tap(page,93,397)
  // Even the lowest possible roll beats this defense by at least 4.
  await page.keyboard.type('1')
  await page.waitForTimeout(450)
  await shot(page,'defense')
  await tap(page,278,616)
  await page.waitForTimeout(900)
  await shot(page,'lost')
  assert.equal(packets.length,1)
  assert.equal(packets[0].sessionUuid,room)
  assert.equal(packets[0].mode,'autofire')
  assert.equal(receipts[0].roll.ammoSpent,10)
  assert.equal((await read())[0].loaded,15)
  assert.equal((await history()).length,1)
  await open('pending')
  assert.ok(await pending())
  assert.equal(packets.length,1)
  await tap(page,113,152)
  await page.waitForTimeout(1500)
  await shot(page,'replayed')
  assert.deepEqual(packets[1],packets[0])
  assert.deepEqual(receipts[1],receipts[0])
  assert.ok(!await pending())
  assert.equal((await read())[0].loaded,15)
  assert.equal((await history()).length,1)
  await tap(page,132,545)
  await shot(page,'damage')
  await tap(page,278,527)
  await page.waitForTimeout(1100)
  await shot(page,'resolved')
  assert.equal(packets.length,3)
  assert.equal(packets[2].kind,'damage')
  assert.notEqual(packets[2].actionId,packets[0].actionId)
  const hit=receipts[2].roll
  assert.equal(hit.dice.length,2)
  assert.equal(hit.total,(hit.dice[0]+hit.dice[1])*4)
  assert.equal(hit.damageOptions.ablation,2)
  const events=await history()
  assert.deepEqual(events.map(e=>e.clientActionId).sort(),[packets[0].actionId,packets[2].actionId].sort())
  assert.equal(events.find(e=>e.data.damageRoll).data.result.total,hit.total)
  await open('after')
  const [after]=await read()
  assert.equal(after.loaded,15)
  assert.equal(after.lastAttack.damageResolved,true)
  await tap(page,132,545)
  assert.equal(packets.length,3)
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-15),errors)
  throw error
} finally { await browser.close() }
