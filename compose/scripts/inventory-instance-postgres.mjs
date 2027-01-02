import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,login,shot,tap}=await sessionFixture(origin,hero,'inventory-instance')
try {
  const owner=await login('owner')
  assert.equal((await owner.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:1',device:'mobile',revision:59,status:'dismissed'}})).status(),204)
  const read=async()=>json(await owner.request.get(actor))
  const values=doc=>doc.data.values.items.sections[0]
  const first=await read()
  const original=values(first).items[0]
  assert.equal(original.params.length_ft,50)

  async function visit(name){
    await owner.goto('about:blank')
    const loaded=owner.waitForResponse(r=>r.url()===actor && r.ok(),{timeout:18000})
    await owner.goto(origin+'/char/'+hero+'?tab=inventory',{waitUntil:'domcontentloaded'})
    await loaded
    await owner.waitForSelector('canvas')
    await owner.waitForTimeout(1400)
    await shot(owner,name)
  }
  let schemaLoaded=false
  async function edit(){
    await tap(owner,64,369)
    await shot(owner,'instance-menu')
    const schema = !schemaLoaded && owner.waitForResponse(r=>r.url().startsWith(origin+'/api/item-types?') && r.ok(),{timeout:12000})
    await tap(owner,92,479)
    if(schema)await schema
    schemaLoaded=true
    // Settle the drawer after the lazy schema has changed the content height.
    await owner.waitForTimeout(1000)
    await owner.evaluate(()=>new Promise(ready=>requestAnimationFrame(()=>requestAnimationFrame(ready))))
    await shot(owner,'instance-editor')
  }
  async function set(x,y,value){
    await tap(owner,x,y)
    await owner.keyboard.press('Control+A')
    await owner.keyboard.press('Backspace')
    await owner.waitForTimeout(140)
    if(/^\d+$/.test(value))await owner.keyboard.type(value,{delay:75})
    else await owner.keyboard.insertText(value)
    await owner.waitForTimeout(180)
  }
  const endpoint=actor+'/data'
  async function save(){
    const saved=owner.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH' && r.ok(),{timeout:12000})
    await tap(owner,322,880)
    return saved
  }
  await visit('bag-before')
  await edit()
  await set(125,815,'30')
  await set(120,347,'Походная верёвка')
  await shot(owner,'instance-draft')
  for(const width of [834,1440,390]){
    await owner.setViewportSize({width,height:915})
    await owner.waitForTimeout(550)
    await shot(owner,'instance-draft-'+width)
  }
  await save()
  const changed=await read()
  const saved=values(changed).items[0]
  assert.equal(changed.version,first.version+1)
  assert.deepEqual(saved,{...original,params:{...original.params,length_ft:30},
    override:{...original.override,name:'Походная верёвка'}})
  assert.deepEqual(values(changed).slots,values(first).slots)
  await waitForSavedSheet(owner,first.userId,hero,changed.version,0)

  await visit('bag-reopened')
  await edit()
  await tap(owner,131,692)
  await shot(owner,'instance-restored-defaults')
  await save()
  const reset=await read()
  assert.equal(reset.version,first.version+2)
  assert.deepEqual(values(reset).items,[{...original,params:{...original.params,length_ft:30}}])
  assert.deepEqual(values(reset).slots,values(first).slots)
  await waitForSavedSheet(owner,first.userId,hero,reset.version,0)
  await visit('bag-after-reset')
  await edit()
  await set(125,815,'0')
  await shot(owner,'instance-invalid-length')
  await tap(owner,322,880)
  await tap(owner,237,886)
  assert.deepEqual((await read()).data.values.items,reset.data.values.items)
  assert.equal((await read()).version,reset.version)
  assert.deepEqual(requests.filter(line=>line.includes(' PATCH ')),[
    'owner 200 PATCH /api/char/'+hero+'/data',
    'owner 200 PATCH /api/char/'+hero+'/data',
  ])
  assert.deepEqual(errors,[])
  console.log('Verified edition-scoped inventory fields, durable overrides and reset without changing the stack or its cell')
} finally {
  await browser.close()
}
