import assert from 'node:assert/strict'

// Both editor and player roles are synthetic. Navigation should not unmount the
// session on each selection. Full reload tests the persisted relation trail.
export async function worldSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  const base=url+'#/sessions/table'
  const port=base+'?view=locations&location=41'
  const person=base+'?view=npcs&npc=53'
  const endpoint=url+'api/sessions/table/'
  const writes=()=>requests.filter(s=>/^PATCH \/sessions\/table\/(locations|npcs|quests|materials)/.test(s))
  const start=writes().length
  async function tap(x,y){
    await page.mouse.click(x,y,{delay:55})
    await page.waitForTimeout(475)
  }
  async function address(expected) {
    await page.waitForURL(expected,{timeout:6500})
    assert.equal(page.url(),expected)
  }
  async function reload(){
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1750)
  }
  // Returning from another app screen reuses the saved session key.
  // An old story tab must not win over the requested location.
  await page.goto(base+'?view=story')
  await reload()
  await page.goto(url+'#/handbook')
  await page.waitForTimeout(1000)
  const warm=page.waitForResponse(r=>r.url()===endpoint+'world' && r.ok(),{timeout:8000})
  await page.goto(port)
  await warm
  await address(port)
  await capture('world-return-link',1000)
  await reload()
  await capture('world-port')
  const history=await page.evaluate(()=>window.history.length)
  const loads=requests.filter(r=>r==='GET /sessions/table/world').length
  await tap(910,620)
  await address(person)
  assert.equal(await page.evaluate(()=>window.history.length),history)
  assert.equal(requests.filter(r=>r==='GET /sessions/table/world').length,loads)
  await reload()
  await capture('world-npc-return')
  await tap(831,116)
  await address(port)
  await tap(451,243)
  await tap(540,292)
  await address(base+'?view=locations&location=42')
  await capture('world-child')
  await tap(552,192)
  await page.keyboard.press('ArrowDown')
  await address(base+'?view=locations&location=44')
  await page.keyboard.press('ArrowUp')
  await address(base+'?view=locations&location=42')
  await page.keyboard.press('ArrowUp')
  await address(port)
  await tap(450,243)
  assert.equal(writes().length,start)
  const move=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint+'locations/44/move',{timeout:8500})
  await page.mouse.move(544,293)
  await page.mouse.down()
  await page.waitForTimeout(760)
  await page.mouse.move(543,232,{steps:16})
  await page.mouse.up()
  assert.deepEqual((await move).request().postDataJSON(),{parentLocationId:41,beforeLocationId:null})
  await address(base+'?view=locations&location=44')
  await capture('world-nested')
  await tap(523,244)
  await address(port)
  await tap(1250,186)
  await tap(1004,194)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('Dock',{delay:45})
  if (process.argv.includes('--restore-form')) {
    await page.waitForTimeout(350)
    await reload()
    await address(port)
    await tap(1250,186)
    await capture('world-restored',600)
    assert.equal(writes().length,start+1)
  }
  await tap(398,36)
  await capture('world-combat')
  assert.equal(page.url(),port)
  await tap(80,97)
  await capture('world-field')
  await tap(650,36)
  await capture('world-discard')
  assert.equal(page.url(),port)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(480)
  // A new permalink (including browser Back) must also respect the
  // unfinished in-place field. Dismissal keeps the same edit alive.
  await page.goto(person)
  await capture('world-link-guard',850)
  await address(port)
  assert.equal(writes().length,start+1)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(480)
  const previous=await (await page.request.get(endpoint+'world')).json()
  const actor=previous.locations.find(r=>r.id===41)
  const newer='Капитан вернулся к причалу'
  const intercept=async r=>{
    const data=structuredClone(previous)
    data.locations.find(row=>row.id===41).description=newer
    await r.fulfill({json:data})
  }
  await page.route(endpoint+'world',intercept,{times:1})
  const conflict=process.argv.includes('--world-conflict')
  if (conflict) {
    await page.route(endpoint+'locations/41?*',async route=>{
      const other=await page.request.patch(endpoint+'locations/41',{data:{
        ...route.request().postDataJSON(),name:'Другая пристань',editVersion:'fixture-v2',
      }})
      assert.ok(other.ok())
      await route.continue()
    },{times:1})
  }
  const save=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url().split('?')[0]===endpoint+'locations/41',{timeout:8500})
  await tap(946,243)
  const response=await save
  const sent=response.request()
  assert.equal(new URL(sent.url()).searchParams.get('expectedVersion'),actor.editVersion)
  const update=sent.postDataJSON()
  assert.equal(update.description,newer)
  assert.equal(update.name,'Dock')
  assert.deepEqual(update.relations,actor.relations)
  if (conflict) {
    assert.equal(response.status(),409)
    await capture('world-conflict',1200)
    const actual=await (await page.request.get(endpoint+'world')).json()
    assert.equal(actual.locations.find(r=>r.id===41).name,'Другая пристань')
    assert.equal(writes().length,start+3)
    return
  }
  assert.ok(response.ok())
  assert.equal(writes().length,start+2)
  await capture('world-saved')
  // An old link owned by a GM must not load GM data for an ordinary player.
  const visitor=requests.length
  await page.goto(url+'#/sessions/mail?view=quests&quest=61')
  await reload()
  await capture('world-player')
  const after=requests.slice(visitor)
  assert.ok(after.includes('GET /sessions/mail'))
  assert.ok(!after.some(r=>r.includes('/sessions/mail/world')||r.includes('/sessions/mail/materials')))
}
