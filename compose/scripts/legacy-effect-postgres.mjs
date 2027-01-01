import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,errors,actor,login,shot,tap}=await sessionFixture(origin,hero,'legacy-effect')
try {
  const owner=await login('owner')
  assert.equal((await owner.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:1',device:'mobile',revision:59,status:'dismissed'}})).status(),204)
  const {data:{values:{states}},version}=await json(await owner.request.get(actor))
  assert.equal(states.length,2)
  assert.ok(states.every(row=>!row.uid),'The fixture must open with unnormalized instances')

  const loaded=owner.waitForResponse(r=>r.url()===actor && r.ok(),{timeout:18000})
  await owner.goto(origin+'/char/'+hero,{waitUntil:'domcontentloaded'})
  await loaded
  await owner.waitForSelector('canvas')
  await owner.waitForTimeout(1200)
  await owner.evaluate(()=>new Promise(ready=>requestAnimationFrame(()=>requestAnimationFrame(ready))))
  await tap(owner,357,123)
  await shot(owner,'sheet-statuses')
  await tap(owner,118,780)
  await shot(owner,'legacy-editor')
  await tap(owner,103,811)
  await shot(owner,'remove-confirmation')
  const saving=owner.waitForResponse(r=>r.url()===actor+'/data' && r.request().method()==='PATCH' && r.ok(),{timeout:10000})
  await tap(owner,311,884)
  const receipt=await saving
  assert.deepEqual(receipt.request().postDataJSON().patches,[{op:'set',path:['values','states'],value:[states[1]]}])
  const saved=await json(await owner.request.get(actor))
  assert.equal(saved.version,version+1)
  assert.deepEqual(saved.data.values.states,[states[1]])
  await shot(owner,'one-imported-copy-remains')
  assert.deepEqual(errors,[])
  console.log('Verified removal of one unkeyed imported effect without changing the other copy')
} finally {
  await browser.close()
}
