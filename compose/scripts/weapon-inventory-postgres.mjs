import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,login,shot,tap}=await sessionFixture(origin,hero,'weapon-inventory')
try {
  const owner=await login('owner')
  assert.equal((await owner.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:1',device:'mobile',revision:59,status:'dismissed'}})).status(),204)
  const read=async()=>json(await owner.request.get(actor))
  const states=doc=>doc.data.values
  const bag=doc=>states(doc).items.sections[0]
  const first=await read()
  const stack=bag(first).items[0],legacy=bag(first).items[1]
  assert.equal(stack.count,5)
  assert.equal(legacy.item_id,827)
  const loaded=owner.waitForResponse(r=>r.url()===actor && r.ok(),{timeout:18000})
  await owner.goto(origin+'/char/'+hero+'?tab=inventory',{waitUntil:'domcontentloaded'})
  await loaded
  await owner.waitForSelector('canvas')
  await owner.waitForTimeout(1600)
  async function save(x=321,y=884){
    const receipt=owner.waitForResponse(r=>r.url()===actor+'/data' && r.request().method()==='PATCH' && r.ok(),{timeout:12000})
    await tap(owner,x,y)
    const response=await receipt
    assert.deepEqual(response.request().postDataJSON().patches.map(patch=>patch.path),
      [['values','items'],['values','weapon']],'Move must be one atomic sheet edit')
    return response
  }

  await shot(owner,'bag-before')
  await tap(owner,64,369)
  await shot(owner,'ordinary-stack-menu')
  await tap(owner,111,530)
  await shot(owner,'quantity-picker')
  await tap(owner,120,698)
  await owner.keyboard.press('Control+A')
  await owner.keyboard.press('Backspace')
  await owner.waitForTimeout(140)
  await owner.keyboard.type('2',{delay:75})
  await shot(owner,'quantity-selected')
  for(const width of [834,1440,390]){
    await owner.setViewportSize({width,height:915})
    await owner.waitForTimeout(550)
    await shot(owner,'quantity-'+width)
  }
  const firstMove=await save()
  const replay=await owner.request.patch(actor+'/data',{data:firstMove.request().postData(),
    headers:{'Content-Type':'application/json'}})
  assert.deepEqual(await json(replay),await firstMove.json())
  const partial=await read()
  assert.equal(partial.version,first.version+1)
  assert.deepEqual(bag(partial).slots,bag(first).slots)
  assert.deepEqual(bag(partial).items,[{...stack,count:3},legacy])
  const copies=states(partial).weapon
  assert.equal(copies.length,2)
  assert.equal(new Set(copies.map(row=>row.uid)).size,2)
  for(const copy of copies){
    assert.notEqual(copy.uid,stack.uid)
    assert.deepEqual(copy.params,stack.params)
    assert.deepEqual(copy.override,stack.override)
    assert.equal(copy.count,undefined)
  }
  await waitForSavedSheet(owner,first.userId,hero,partial.version,0)

  await tap(owner,160,368)
  await shot(owner,'old-magic-menu')
  await tap(owner,112,529)
  await shot(owner,'transfer-needs-base')
  await tap(owner,218,813)
  await shot(owner,'eligible-bases')
  await tap(owner,250,884)
  const cancelled=await read()
  assert.equal(cancelled.version,partial.version)
  assert.deepEqual(states(cancelled).items,states(partial).items)
  await tap(owner,218,813)
  await tap(owner,141,161)
  await shot(owner,'chosen-base')
  await tap(owner,320,884)
  await shot(owner,'transfer-with-base')
  await save()
  const after=await read()
  assert.equal(after.version,first.version+2)
  assert.deepEqual(bag(after).items,[{...stack,count:3}])
  assert.deepEqual(bag(after).slots,{[stack.uid]:0})
  assert.deepEqual(states(after).weapon,[...copies,{
    uid:legacy.uid,item_id:828,magic_item_id:827,params:legacy.params,override:legacy.override,
  }])
  await shot(owner,'bag-after')
  assert.deepEqual(errors,[])
  assert.deepEqual(requests.filter(line=>line.includes(' PATCH ')),[
    'owner 200 PATCH /api/char/'+hero+'/data',
    'owner 200 PATCH /api/char/'+hero+'/data',
  ])
  console.log('Verified partial stack transfer and one atomic legacy base selection with preservation of UID, state and cell')
} finally {
  await browser.close()
}
