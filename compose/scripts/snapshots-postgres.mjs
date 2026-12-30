import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {waitForPrimaryAction} from './canvas-actions.mjs'
import {sessionFixture,json} from './postgres-session.mjs'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor}=await sessionFixture(origin,hero,'snapshots')
try {
  const page=await login('owner'),reader=await login('guest')
  const endpoint=actor+'/snapshot-copy'
  const original=await json(await page.request.get(actor))
  const visit=async tab=>{
    await page.goto(origin+'/char/'+hero+'?tab='+tab,{waitUntil:'domcontentloaded'})
    await page.waitForSelector('canvas',{timeout:20000})
    await page.waitForSelector('#dnd-loading',{state:'detached'})
    await page.waitForTimeout(2100)
  }
  async function edit(value,version){
    await visit('personality')
    await tap(page,94,276)
    await tap(page,95,810)
    await page.keyboard.press('Control+a')
    await page.keyboard.insertText(value)
    const saved=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:10000})
    await tap(page,318,886)
    const reply=await saved
    assert.ok(reply.ok())
    assert.equal(reply.request().postDataJSON().patches[0].value,value)
    await waitForSavedSheet(page,original.userId,hero,version,0)
  }
  async function list(label){
    await visit('history')
    await shot(page,label+'-history')
    const verified=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:10000})
    await tap(page,302,242)
    await verified
    await page.waitForTimeout(650)
    await shot(page,label+'-list')
  }
  await edit('Моряк',original.version+1)
  await list('first')
  await tap(page,292,785)
  await shot(page,'compare')
  await tap(page,312,883)
  await shot(page,'confirm')
  let first,copy
  await waitForPrimaryAction(page,260,527)
  const lost=page.waitForEvent('requestfailed',{predicate:r=>r.url()===endpoint,timeout:12000})
  await page.route(endpoint,async route=>{
    first=route.request().postData()
    const reply=await route.fetch()
    copy=await json(reply)
    await route.abort('failed')
  },{times:1})
  await tap(page,260,527)
  await lost
  assert.ok(copy.uuid && copy.uuid!==hero)
  const copied=origin+'/api/char/'+copy.uuid
  assert.equal((await reader.request.get(copied)).status(),401)
  const restored=await json(await page.request.get(copied))
  const expected=structuredClone(original.data)
  expected.values.name+=' · снимок'
  assert.deepEqual(restored.data,expected)
  assert.equal(restored.publicVisible,false)
  assert.equal(restored.sourceVersionId,original.sourceVersionId)
  await shot(page,'lost')
  await edit('Капитан',original.version+2)
  const advanced=await json(await page.request.get(actor))
  assert.equal(advanced.data.values.person_origin,'Капитан')
  await list('second')
  await tap(page,296,784)
  await shot(page,'pending')
  await tap(page,312,883)
  await shot(page,'retry-confirm')
  await waitForPrimaryAction(page,257,526)
  const replay=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===endpoint,{timeout:10000})
  await tap(page,257,526)
  const reply=await replay
  assert.equal(reply.request().postData(),first,'retry changed the original snapshot request')
  assert.equal((await json(reply)).uuid,copy.uuid)
  await page.waitForURL(origin+'/#/char/'+copy.uuid,{timeout:10000})
  await shot(page,'restored')
  assert.deepEqual(await json(await page.request.get(actor)),advanced)
  assert.equal((await json(await page.request.get(origin+'/api/chars'))).chars.length,2)
  // A second device edits the sheet after the owner has selected a different
  // snapshot. Re-read the source before posting any new copy.
  await list('stale')
  await tap(page,292,657)
  await shot(page,'before-race')
  await tap(page,312,883)
  await shot(page,'race-confirm')
  await waitForPrimaryAction(page,260,527)
  const writer=await login('owner')
  const update=await json(await writer.request.patch(actor+'/data',{data:{
    baseVersion:advanced.version,mutationId:randomUUID(),
    patches:[{op:'set',path:['values','notes'],value:'Другая вкладка'}]}}))
  assert.equal(update.version,advanced.version+1)
  const verify=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:10000})
  const writes=[]
  page.on('request',req=>{if(req.url()===endpoint)writes.push(req.method())})
  await tap(page,260,527)
  const checked=await json(await verify)
  assert.equal(checked.version,update.version)
  await page.waitForTimeout(900)
  await shot(page,'stale-rejected')
  await waitForPrimaryAction(page,311,883)
  const reload=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:10000})
  await tap(page,311,883)
  assert.equal((await json(await reload)).version,update.version)
  await waitForSavedSheet(page,original.userId,hero,update.version,0)
  await page.waitForTimeout(800)
  await shot(page,'refreshed')
  const verifyAgain=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:10000})
  await tap(page,302,242)
  assert.equal((await json(await verifyAgain)).version,update.version)
  await page.waitForTimeout(500)
  await shot(page,'fresh-list')
  assert.deepEqual(writes,[])
  assert.deepEqual(await json(await page.request.get(actor)),checked)
  assert.equal(checked.data.values.notes,'Другая вкладка')
  assert.deepEqual(errors,[])
} finally {
  console.log(requests.slice(-12),errors)
  await browser.close()
}
