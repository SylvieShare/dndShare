import assert from 'node:assert/strict'

// A new copy has its own slot, identity, charges and attunement.
// Only the synthetic local actor receives edits.
export async function equipmentSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const actor=url+'api/char/relic'
  const start=requests.length
  const read=async()=> (await (await page.request.get(actor)).json()).data.values
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:65});await page.waitForTimeout(540)}
  const reload=async()=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions' && r.ok())
    await page.goto(url+'#/char/relic?tab=inventory')
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1750)
    assert.equal(new URLSearchParams(new URL(page.url()).hash.split('?')[1]).get('tab'),'inventory')
  }
  async function save(x,y) {
    const next=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:8500})
    await tap(x,y)
    const result=await next
    assert.ok(result.ok())
    await page.waitForTimeout(1350)
    return (await read()).items
  }
  await reload()
  await capture('gear-empty')
  await tap(58,389)
  await tap(286,753)
  await capture('gear-catalogue')
  await tap(190,95)
  await tap(142,245)
  await capture('pick-magic')
  await tap(142,215)
  await capture('pick-card')
  const inventoryUrl=page.url()
  await tap(188,431)
  await capture('pick-linked-base')
  assert.equal(page.url(),inventoryUrl)
  await tap(321,883)
  await capture('pick-return')
  await tap(319,883)
  await capture('gear-selected')
  await tap(342,816)
  await tap(314,882)
  await capture('gear-options')
  await tap(265,727)
  await capture('gear-bases')
  await tap(112,830)
  await capture('gear-ready')
  assert.ok(requests.slice(start).every(r=>r.startsWith('GET ')))
  const inventory=await save(318,884)
  const bag=inventory.sections[0]
  assert.equal(bag.items.length,2)
  const [a,b]=bag.items
  assert.notEqual(a.uid,b.uid)
  assert.deepEqual([bag.slots[a.uid],bag.slots[b.uid]],[0,1])
  for(const entry of bag.items) {
    assert.equal(entry.count,1)
    assert.equal(entry.item_id,231)
    assert.equal(entry.params.armor_base_item_id,230)
    assert.equal(entry.params.magic.max_use,4)
    assert.equal(entry.params.magic.remaining,4)
  }
  await capture('gear-two')
  await tap(58,389)
  await capture('gear-detail')
  const attuned=await save(133,608)
  assert.equal(attuned.sections[0].items.find(i=>i.uid===a.uid).params.magic.attuned,true)
  assert.deepEqual(attuned.sections[0].items.find(i=>i.uid===b.uid),b)
  await tap(58,389)
  await capture('gear-attuned')
  const worn=await save(115,500)
  assert.equal(worn.equipped[0].uid,a.uid)
  assert.equal(worn.equipped[0].params.magic.attuned,true)
  assert.equal(worn.equipped[0].params.magic.remaining,4)
  assert.equal(worn.sections[0].slots[a.uid],0)
  assert.deepEqual(worn.sections[0].items,[b])
  await reload()
  await capture('gear-reopened')
  assert.deepEqual((await read()).items,worn)
  assert.deepEqual(requests.slice(start).filter(r=>!r.startsWith('GET ')),Array(3).fill('PATCH /char/relic/data'))

  // A second item uses a fixed base and an adjustable defensive bonus.
  await tap(82,179)
  await tap(128,244)
  await capture('pick-attack')
  await tap(184,95)
  await tap(115,245)
  await capture('pick-attack-magic')
  await tap(119,218)
  await capture('pick-attack-card')
  await tap(320,884)
  await capture('gear-fixed-base')
  await save(320,884)
  const [chosen]=(await read()).weapon
  assert.deepEqual([chosen.item_id,chosen.magic_item_id],[232,233])
  assert.ok(chosen.uid && chosen.uid!==a.uid && chosen.uid!==b.uid)
  await tap(139,254)
  await capture('gear-transfer')
  await save(155,491)
  const [transferred]=(await read()).weapon
  assert.equal(transferred.uid,chosen.uid)
  assert.equal(transferred.params.magic.bonus_transfer,2)
  await capture('gear-defence')
  await tap(139,254)
  await save(144,405)
  const after=await read()
  assert.equal(after.weapon.length,0)
  const back=after.items.sections[0].items.find(i=>i.uid===chosen.uid)
  assert.deepEqual([back.item_id,back.magic_item_id,back.count,back.params.magic.bonus_transfer],[232,233,1,2])
  assert.equal(after.items.equipped[0].uid,a.uid)
  await reload()
  await capture('gear-returned')
  assert.deepEqual((await read()).items,after.items)
  assert.deepEqual(requests.slice(start).filter(r=>!r.startsWith('GET ')),Array(6).fill('PATCH /char/relic/data'))
}
