import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords,waitForSavedSheet} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor,sessions}=await sessionFixture(origin,hero,'red-ammo')
try {
  const page=await login('owner'),master=await login('guest')
  const uuid='62000000-0000-4000-8000-000000000010',room=sessions+'/'+uuid
  const endpoint=actor+'/red-roll'
  const read=async()=>json(await page.request.get(actor))
  const history=async()=> (await json(await master.request.get(room+'/events'))).events
  const pending=async()=> (await profileRecords(page)).keys.some(key=>key.endsWith(':red-roll:'+hero))
  const open=async label=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+hero+'?tab=inventory&session='+uuid,{waitUntil:'domcontentloaded'})
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    await shot(page,label)
  }
  await open('initial')
  await tap(page,225,546)
  await shot(page,'ammo-picker')
  const reloaded=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:10000})
  await tap(page,150,493)
  await json(await reloaded)
  const loaded=(await read()).data.values.inventory.entries
  assert.equal(loaded[0].ammoUid,'special')
  assert.equal(loaded[0].loaded,1)
  assert.equal(loaded[1].count,3)
  assert.equal(loaded[2].count,2)
  await shot(page,'loaded')
  await tap(page,60,546)
  await shot(page,'attack-dialog')
  await tap(page,92,407)
  await page.keyboard.type('1')
  await shot(page,'defense')
  const attacked=page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='POST',{timeout:10000})
  await tap(page,280,631)
  const attack=await json(await attacked)
  assert.equal(attack.roll.ammoSpent,1)
  assert.equal(attack.roll.success,true)
  const attackedSheet=await read()
  const fired=attackedSheet.data.values.inventory.entries
  assert.equal(fired[0].loaded,0)
  assert.equal(fired[0].lastAttack.ammoKey,'ammo-arrow-sleep')
  await waitForSavedSheet(page,attackedSheet.userId,hero,attack.version,0)
  await page.waitForTimeout(450)
  await shot(page,'fired')
  await tap(page,135,548)
  await shot(page,'effect-dialog')
  const packets=[],receipts=[]
  await page.route(endpoint,async route=>{
    packets.push(route.request().postDataJSON())
    const response=await route.fetch()
    if(response.ok()){
      receipts.push(await response.json())
      if(packets.length===1)return route.abort()
    }
    await route.fulfill({response})
  })
  await tap(page,280,550)
  await page.waitForTimeout(950)
  await shot(page,'lost-effect-receipt')
  assert.equal(packets.length,1)
  assert.equal(packets[0].kind,'damage')
  assert.equal(packets[0].sessionUuid,uuid)
  assert.equal(receipts[0].roll.ammoSpent,0)
  assert.deepEqual(receipts[0].roll.dice,[])
  assert.equal(receipts[0].roll.total,0)
  assert.match(receipts[0].roll.effect,/усыпляет/)
  assert.equal(receipts[0].roll.damageOptions.ablation,0)
  assert.ok(await pending())

  await open('pending')
  assert.equal(packets.length,1)
  await tap(page,113,152)
  await page.waitForTimeout(1400)
  await shot(page,'effect-confirmed')
  assert.deepEqual(packets[1],packets[0])
  assert.deepEqual(receipts[1],receipts[0])
  assert.ok(!await pending())
  const rows=(await read()).data.values.inventory.entries
  assert.equal(rows[0].lastAttack.damageResolved,true)
  assert.equal(rows[0].loaded,0)
  assert.deepEqual(rows.slice(1),loaded.slice(1))
  const events=await history()
  assert.equal(events.length,2)
  const effect=events.find(event=>event.id===receipts[0].eventId)
  assert.equal(effect.action,'Эффект · Стрела (усыпляющая)')
  assert.equal(effect.data.red.effect,receipts[0].roll.effect)
  assert.equal(effect.data.impacts,undefined)

  const guide=await master.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:3',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  const connected=master.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
  await master.goto(origin+'/sessions/'+uuid+'?view=events',{waitUntil:'domcontentloaded'})
  await connected
  await master.waitForSelector('canvas')
  await master.waitForTimeout(1800)
  await shot(master,'effect-in-master-chronicle')
  assert.ok(!requests.some(r=>r.includes(' POST ')&&r.endsWith('/impacts')))
  assert.deepEqual(errors,[])
  console.log('Verified special reload, one spent round, zero damage and one manual effect after retry')
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
