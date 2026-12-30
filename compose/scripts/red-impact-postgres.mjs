import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor,sessions}=await sessionFixture(origin,hero,'red-impact')
try {
  const page=await login('guest'),owner=await login('owner')
  const uuid='62000000-0000-4000-8000-000000000010',room=sessions+'/'+uuid
  const read=async()=>json(await owner.request.get(actor))
  const events=async()=> (await json(await page.request.get(room+'/events'))).events
  const roll=async(kind,title)=>json(await owner.request.post(actor+'/red-roll',{data:{
    version:(await read()).version,actionId:randomUUID(),sessionUuid:uuid,kind,title,entryUid:'air',
  }}))
  await roll('attack','Атака · Пневматический пистолет')
  const damage=await roll('damage','Урон · Кислота')
  assert.equal(damage.roll.total,0)
  assert.equal(damage.roll.damageOptions.ablationOnly,true)
  const guide=await page.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:3',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  const open=async label=>{
    await page.goto('about:blank')
    const connected=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await page.goto(origin+'/sessions/'+uuid+'?view=events',{waitUntil:'domcontentloaded'})
    await connected
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    await shot(page,label)
  }
  const packets=[],receipts=[]
  await page.route(room+'/impacts',async route=>{
    packets.push(route.request().postDataJSON())
    const response=await route.fetch()
    if(response.ok()){
      receipts.push(await response.json())
      if(packets.length===1)return route.abort()
    }
    await route.fulfill({response})
  })
  await open('initial')
  await tap(page,114,406)
  await shot(page,'targets')
  await tap(page,109,463)
  await shot(page,'selected')
  await tap(page,273,532)
  await page.waitForTimeout(1000)
  await shot(page,'lost')
  assert.equal(packets.length,1)
  assert.equal(packets[0].eventId,damage.eventId)
  assert.equal(packets[0].red,undefined)
  assert.deepEqual(packets[0].targets[0].target,{kind:'character',charUuid:hero})
  assert.ok(!requests.some(r=>r.startsWith('guest ')&&r.includes('/api/char/'+hero)))
  assert.ok(!(await profileRecords(page)).keys.some(key=>key.endsWith(':sheet:'+hero)||key.endsWith(':sheet-library:'+hero)))
  const pending=async()=> (await profileRecords(page)).keys.some(key=>key.endsWith(':chronicle:'+uuid))
  assert.ok(await pending())
  await open('pending')
  await tap(page,130,210)
  await page.waitForTimeout(1400)
  await shot(page,'confirmed')
  assert.deepEqual(packets[1],packets[0])
  assert.deepEqual(receipts[1].event,receipts[0].event)
  assert.ok(!await pending())
  const rows=(await events()).find(e=>e.id===damage.eventId).data.impacts
  assert.equal(rows.length,1)
  assert.equal(rows[0].red.beforeSP,11)
  assert.equal(rows[0].red.afterSP,10)
  assert.equal(rows[0].hpLost,0)
  assert.equal((await read()).data.values.health.current,40)
  await open('recovered')
  assert.equal(packets.length,2)
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
