import assert from 'node:assert/strict'
import {profileRecords} from './profile-boundary-smoke.mjs'
import {sessionFixture,json} from './postgres-session.mjs'
import {openResources} from './postgres-resources.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,players,login,shot,tap}=await sessionFixture(origin,hero,'resource-race')
try {
  const {master,uuid,room,owner}=await players()
  const a=owner.page,b=await login('owner'),endpoint=actor+'/data'
  assert.notEqual(a.context(),b.context())
  const open=(page,label)=>openResources(page,actor,uuid,shot,label)
  const read=async()=>await json(await b.request.get(actor))
  const value=async()=> (await read()).data.values.resources[0].value
  const events=async()=> (await json(await master.request.get(room+'/events'))).events.filter(e=>e.type==='resource_used')
  const change=async(page,x,status)=>{
    const done=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint,{timeout:10000})
    await tap(page,x,308)
    const result=await done
    assert.equal(result.status(),status)
    await page.waitForTimeout(800)
    return result.request().postDataJSON()
  }
  const pending=async()=> (await profileRecords(a)).keys.some(key=>key.endsWith(':pending'))
  const writes=[]
  a.on('request',r=>{if(r.method()==='PATCH'&&r.url()===endpoint)writes.push(r.postDataJSON())})
  await Promise.all([open(a,'a'),open(b,'b')])
  // Hold A's original version until B has committed its own counter and event.
  const gate=Promise.withResolvers(),arrived=Promise.withResolvers()
  await a.route(endpoint,async route=>{
    if(route.request().method()!=='PATCH')return route.continue()
    arrived.resolve()
    await gate.promise
    return route.continue()
  })
  const stale=change(a,119,409)
  const concurrent=async()=>{
    try {
      await Promise.race([arrived.promise,stale])
      const winner=await change(b,155,200)
      assert.equal(await value(),4)
      assert.deepEqual((await events()).map(e=>e.clientActionId),[winner.metadata[0].events[0].clientActionId])
    } finally { gate.resolve() }
  }
  await Promise.all([stale,concurrent()])
  await a.unroute(endpoint)
  await shot(a,'concurrent')
  await open(a,'concurrent-reload')
  assert.ok(await pending())
  assert.equal(writes.length,1)
  await tap(a,75,220)
  await shot(a,'compare-first')
  await tap(a,240,621)
  await tap(a,277,550)
  await open(a,'accepted')
  assert.ok(!await pending())
  assert.equal(writes.length,1)
  assert.equal(await value(),4)
  // Revoke session membership between the local edit and the atomic PATCH.
  const {chars}=await json(await a.request.get(origin+'/api/chars'))
  const id=chars.find(c=>c.uuid===hero).id
  await a.route(endpoint,async route=>{
    if(route.request().method()!=='PATCH')return route.continue()
    assert.ok((await master.request.delete(room+'/participants/'+id)).ok())
    return route.continue()
  },{times:1})
  await change(a,82,403)
  await open(a,'revoked')
  await tap(a,75,220)
  await shot(a,'detachable')
  await tap(a,230,550)
  await shot(a,'before-race')
  assert.equal(writes.length,2)
  await open(b,'outside')
  const outside=await change(b,118,200)
  assert.equal(outside.metadata?.length??0,0)
  assert.equal(await value(),2)
  await tap(a,277,550)
  await shot(a,'interrupted')
  assert.equal(writes.length,2)
  assert.ok(await pending())
  // No dismissal or reload: resolve the refreshed comparison directly.
  await tap(a,236,620)
  await shot(a,'skip')
  await tap(a,276,550)
  await open(a,'reloaded')
  assert.ok(!await pending(),'the refreshed comparison must allow skipping the stale change')
  assert.equal(writes.length,2)
  assert.deepEqual(errors.filter(e=>e!=='owner 403 /api/sessions/'+uuid),[
    'owner 409 /api/char/'+hero+'/data','owner 403 /api/char/'+hero+'/data',
  ])
  assert.equal(await value(),2)
  assert.equal((await events()).length,1)
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
