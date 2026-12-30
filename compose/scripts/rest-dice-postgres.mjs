import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {openResources} from './postgres-resources.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,players,shot,tap}=await sessionFixture(origin,hero,'rest-dice')
try {
  const {master,uuid,room,owner}=await players()
  const page=owner.page, endpoint=actor+'/data'
  const read=async()=> (await json(await page.request.get(actor))).data.values
  const history=async()=> (await json(await master.request.get(room+'/events'))).events
    .filter(row=>['dice_roll','spell_slot_changed','rest_completed'].includes(row.type)).sort((a,b)=>a.id-b.id)
  async function dialog(label){
    await openResources(page,actor,uuid,shot,label+'-sheet')
    await tap(page,359,35)
    await tap(page,165,227)
    await tap(page,193,109)
    await shot(page,label)
  }
  async function wait(check){
    for(let i=0;i<60;i++){
      if(await check())return
      await page.waitForTimeout(250)
    }
    await shot(page,'failure')
    assert.fail('Rest did not reach expected state')
  }
  const packets=[]
  await page.route(endpoint,async route=>{
    if(route.request().method()!=='PATCH')return route.continue()
    packets.push(route.request().postDataJSON())
    const response=await route.fetch()
    if(packets.length===1 && response.ok())return route.abort()
    return route.fulfill({response})
  })
  await dialog('before')
  await tap(page,183,504)
  await wait(async()=> (await history()).length===1)
  const pending=await read()
  const progress=pending.hp.short_rest_progress
  assert.deepEqual(progress.spent,{d8:1})
  assert.equal(pending.hp.current,4+progress.healed)
  assert.equal(pending.hp.hitDice[0].used,2)
  assert.equal(pending.resources[0].value,1)
  assert.equal(pending.spells.slot_pools.short_rest[0].used,1)
  const [roll]=await history()
  assert.equal(roll.type,'dice_roll')
  assert.equal(roll.data.result.parts[0].rolls[0],progress.face)
  await dialog('resumed')
  await wait(()=>packets.length>=2)
  assert.deepEqual(packets[0],packets[1])
  assert.deepEqual((await read()).hp,pending.hp)
  await tap(page,260,725)
  await wait(async()=> (await history()).length===3)
  await shot(page,'completed')
  const rows=await history()
  assert.deepEqual(rows.map(row=>row.type),['dice_roll','spell_slot_changed','rest_completed'])
  assert.deepEqual(rows[2].data.hitDiceSpent,[{die:'d8',count:1}])
  assert.equal(rows[2].data.hpRecovered,progress.healed)
  assert.deepEqual(rows[2].data.resourcesRecovered,['Печати'])
  const final=await read()
  assert.equal(final.hp.current,pending.hp.current)
  assert.equal(final.hp.short_rest_progress,undefined)
  assert.equal(packets.length,3)
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
