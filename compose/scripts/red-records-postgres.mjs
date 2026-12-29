import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor}=await sessionFixture(origin,hero,'red-records')
try {
  const local=await login('owner'),remote=await login('owner')
  assert.notEqual(local.context(),remote.context())
  const guide=await local.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:3',device:'desktop',revision:59,status:'completed'}})
  assert.equal(guide.status(),204)
  const read=async()=> (await json(await remote.request.get(actor))).data.values.roles[0]
  const dirty=async page=> (await profileRecords(page)).keys.some(key=>key.endsWith(':'+hero+':red-role:exec:specialist'))
  async function open(page,label){
    await page.setViewportSize({width:834,height:1350})
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+hero+'?tab=roles',{waitUntil:'domcontentloaded'})
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    await shot(page,label)
  }
  async function commit(page,y){
    const done=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:8500})
    await tap(page,765,y)
    assert.ok((await done).ok())
    await page.waitForTimeout(950)
  }
  await Promise.all([open(local,'initial'),open(remote,'second')])
  const original=await read()
  await tap(local,128,885)
  await local.keyboard.type('Keep <record>',{delay:35})
  await local.waitForTimeout(750)
  assert.ok(await dirty(local))
  assert.ok(!await dirty(remote))
  assert.deepEqual(await read(),original)
  await local.goto('about:blank')
  await tap(remote,125,885)
  await remote.keyboard.type('Other client',{delay:35})
  await commit(remote,960)
  assert.deepEqual(await read(),{...original,notes:'Other client'})
  await open(local,'conflict')
  await tap(local,698,872)
  await shot(local,'comparison')
  assert.ok(await dirty(local))
  assert.equal((await read()).notes,'Other client')
  await tap(local,579,858)
  await shot(local,'resume')
  assert.equal((await read()).notes,'Other client')
  await commit(local,990)
  assert.ok(!await dirty(local))
  assert.deepEqual(await read(),{...original,notes:'Keep <record>'})
  await open(local,'saved')
  assert.equal(requests.filter(r=>r.includes(' PATCH ')).length,2)
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
