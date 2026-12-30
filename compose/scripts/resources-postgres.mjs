import {profileRecords,waitForSavedSheet} from './profile-boundary-smoke.mjs'
import {openResources} from './postgres-resources.mjs'
import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,players,shot,tap}=await sessionFixture(origin,hero,'resources')
try {
  const {master,uuid,room,owner,peer}=await players()
  const page=owner.page, endpoint=actor+'/data'
  const read=async()=>await json(await page.request.get(actor))
  const history=async viewer=>(await json(await viewer.request.get(room+'/events'))).events
    .filter(e=>['resource_used','spell_slot_changed','rest_completed'].includes(e.type))
  const open=label=>openResources(page,actor,uuid,shot,label)
  let revoke=false
  const packets=[]
  await page.route(endpoint,async route=>{
    if(route.request().method()!=='PATCH')return route.continue()
    const packet=route.request().postDataJSON()
    packets.push(packet)
    if(revoke){
      revoke=false
      const {chars}=await json(await page.request.get(origin+'/api/chars'))
      const id=chars.find(c=>c.uuid===hero).id
      assert.ok((await master.request.delete(room+'/participants/'+id)).ok())
    }
    const reply=await route.fetch()
    if(packets.length===1 && reply.ok())return route.abort()
    return route.fulfill({response:reply})
  })
  const wait=async check=>{
    for(let i=0;i<50;i++){
      if(await check())return
      await page.waitForTimeout(250)
    }
    assert.fail('state did not converge: '+JSON.stringify(packets))
  }
  await open('initial')
  const ownerId=(await profileRecords(page)).profile.user.id
  // Server visibility can precede the local receipt. Only the first edit
  // intentionally loses its reply, so let later acknowledgements reach IDB.
  const acknowledged=async()=>waitForSavedSheet(page,ownerId,hero,(await read()).version,0)
  await tap(page,119,308)
  await wait(async()=> (await read()).data.values.resources[0].value===3)
  await shot(page,'lost')
  await open('reopen')
  await tap(page,82,308)
  await wait(async()=> (await history(master)).length===2)
  await shot(page,'spent')
  const after=await read()
  assert.equal(after.data.values.resources[0].value,1)
  await tap(page,359,35)
  await tap(page,165,227)
  await shot(page,'menu')
  await tap(page,193,109)
  await shot(page,'confirm')
  await tap(page,194,335)
  await tap(page,302,503)
  await tap(page,279,684)
  await wait(async()=> (await history(master)).length===4)
  await acknowledged()
  await open('recovered')
  const rows=(await history(master)).sort((a,b)=>a.id-b.id)
  assert.deepEqual(rows.map(e=>e.type),['resource_used','resource_used','spell_slot_changed','rest_completed'])
  assert.deepEqual(rows.slice(0,3).map(e=>e.data.resourceChanges[0].delta),[2,-2,1])
  assert.deepEqual(rows[3].data.resourcesRecovered,['Печати'])
  assert.equal((await read()).data.values.hp.current-4,rows[3].data.hpRecovered)
  assert.deepEqual(await history(peer.page),[])
  assert.deepEqual(errors,[])
  assert.deepEqual(packets[1],packets[0])
  assert.deepEqual(rows.map(e=>e.clientActionId),
    packets.slice(1).flatMap(p=>p.metadata[0].events.map(e=>e.clientActionId)))
  revoke=true
  const refused=page.waitForResponse(r=>r.url()===endpoint&&r.status()===403,{timeout:8500})
  await tap(page,82,308)
  await refused
  await page.waitForTimeout(1400)
  await shot(page,'blocked')
  await open('blocked-reload')
  assert.equal((await read()).data.values.resources[0].value,4)
  assert.equal((await history(master)).length,4)
  const rejection='owner 403 /api/char/'+hero+'/data'
  // The live membership refresh can also observe the removal before the reload.
  assert.deepEqual(errors.filter(e=>e!=='owner 403 /api/sessions/'+uuid),[rejection])
  assert.equal(packets.length,5,'reloading should not replay a rejected edit')
  await tap(page,75,220)
  await shot(page,'comparison')
  await tap(page,230,550)
  await shot(page,'review')
  assert.equal(packets.length,5,'no write before final confirmation')
  await tap(page,276,551)
  await wait(async()=> (await read()).data.values.resources[0].value===1)
  await acknowledged()
  await open('resolved')
  assert.equal(packets.length,6)
  assert.notEqual(packets[4].mutationId,packets[5].mutationId)
  assert.deepEqual(packets[4].patches,packets[5].patches)
  assert.equal(packets[5].metadata?.length??0,0)
  assert.equal((await history(master)).length,4)
  assert.deepEqual(errors.filter(e=>e!=='owner 403 /api/sessions/'+uuid),[rejection])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
