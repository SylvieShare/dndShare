import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor,sessions}=await sessionFixture(origin,hero,'red-checks')
try {
  const page=await login('owner'),master=await login('guest')
  const room='62000000-0000-4000-8000-000000000010',endpoint=actor+'/red-roll'
  const read=async()=> (await json(await page.request.get(actor))).data.values
  const history=async()=> (await json(await master.request.get(sessions+'/'+room+'/events'))).events
  const guide=await page.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:3',device:'desktop',revision:59,status:'completed'}})
  assert.equal(guide.status(),204)
  async function open(tab,label){
    await page.setViewportSize({width:834,height:tab==='roles'?1870:1350})
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+hero+'?tab='+tab+'&session='+room,{waitUntil:'domcontentloaded'})
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    await shot(page,label)
  }
  const packets=[],receipts=[]
  await page.route(endpoint,async route=>{
    const packet=route.request().postDataJSON()
    packets.push(packet)
    const response=await route.fetch()
    if(response.ok()){
      receipts.push(await response.json())
      if(packets.length===4)return route.abort()
    }else console.error('RED action rejected',response.status(),await response.text())
    await route.fulfill({response})
  })
  const send=async(x,y,label)=>{
    const index=packets.length
    await tap(page,x,y)
    await page.waitForTimeout(1100)
    await shot(page,label)
    assert.equal(packets.length,index+1)
    assert.equal(packets[index].sessionUuid,room)
    assert.equal(receipts.length,index+1)
    return receipts[index].roll
  }
  await open('roles','start')
  await tap(page,121,677)
  const backup=await send(534,976,'backup')
  assert.equal(packets[0].roleKey,'lawman')
  assert.equal(backup.dice.length,1)
  assert.equal(backup.total,backup.dice[0])
  assert.equal(backup.success,true)
  assert.match(backup.effect,/через [1-6] раунд/)
  await tap(page,127,997)
  for(let i=0;i<3;i++)await tap(page,643,919)
  const story=await send(630,991,'story')
  assert.equal(packets[1].roleKey,'media')
  assert.equal(packets[1].modifier,3)
  assert.equal(story.success,true)
  assert.equal(story.total,story.dice[0])
  assert.equal(story.dice.length,1)
  await tap(page,121,1387)
  await tap(page,643,912)
  await tap(page,254,980)
  await page.keyboard.type('12')
  const fan=await send(630,1056,'fan')
  assert.equal(packets[2].roleKey,'rockerboy')
  assert.equal(fan.dv,12)
  assert.equal(fan.luckSpent,1)
  assert.equal(fan.total,5+fan.dice[0]+(fan.dice[0]===1?-1:1)*(fan.dice[1]??0))
  assert.equal(fan.success,fan.total>12)
  await open('combat','combat')
  await tap(page,90,1139)
  const body=await send(630,726,'lost')
  assert.equal(packets[3].kind,'injury')
  assert.equal(packets[3].location,'body')
  assert.equal((await read()).health.injuries.length,1)
  await open('combat','pending')
  const pending=async()=> (await profileRecords(page)).keys.some(key=>key.endsWith(':red-roll:'+hero))
  assert.ok(await pending())
  await send(144,154,'replayed')
  assert.deepEqual(packets[3],packets[4])
  assert.deepEqual(receipts[3],receipts[4])
  assert.ok(!await pending())
  await tap(page,181,1139)
  const head=await send(630,726,'head')
  assert.equal(packets[5].location,'head')
  for(const injury of [body,head]){
    assert.equal(injury.diceSides,6)
    assert.equal(injury.dice.length,2)
    assert.equal(injury.total,injury.dice[0]+injury.dice[1])
  }
  const values=await read()
  assert.equal(values.health.current,40)
  assert.equal(values.luck.current,5)
  assert.deepEqual(values.health.injuries.map(i=>i.uid),[packets[3].actionId,packets[5].actionId])
  const events=await history()
  assert.equal(events.length,5)
  for(const [index,packet] of packets.entries()){
    const event=events.find(e=>e.clientActionId===packet.actionId)
    assert.deepEqual(event.data.red,receipts[index].roll)
  }
  await open('combat','final')
  assert.equal(packets.length,6)
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
