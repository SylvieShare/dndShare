import assert from 'node:assert/strict'

export async function experienceSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const writes=[]
  await page.route(url+'api/char/*/data',async route=>{
    const action=route.request()
    writes.push({url:action.url(),packet:action.postDataJSON()})
    const response=await route.fetch()
    assert.ok(response.ok())
    if(writes.length===2)return route.abort()
    return route.fulfill({response})
  })
  await page.setViewportSize({width:390,height:915})
  const read=page.waitForResponse(r=>r.url()===root+'/encounter'&&r.ok())
  await page.goto(url+'#/sessions/table?view=combat')
  await read
  await page.waitForTimeout(1400)
  await tap(144,271)
  await tap(158,386)
  await tap(275,386)
  await capture('experience-menu')
  await tap(148,580)
  await capture('experience-form')
  await tap(62,646)
  await tap(149,698)
  await tap(193,809)
  await capture('experience-lost',1000)
  assert.equal(writes.length,2)
  assert.deepEqual(writes.map(r=>r.packet.patches[0].value),[52,61])
  for(const entry of writes)assert.deepEqual(entry.packet.patches[0].path,['values','lvl','exp'])
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('experience-recover',1800)
  await tap(117,268)
  await capture('experience-granted',900)
  assert.equal(writes.length,3)
  assert.deepEqual(writes[1],writes[2])
  assert.notEqual(writes[0].packet.mutationId,writes[1].packet.mutationId)
  for(const [id,score] of [['hero',52],['companion',61]]) {
    const sheet=await (await page.request.get(url+'api/char/'+id)).json()
    assert.equal(sheet.data.values.lvl.exp,score)
    assert.equal(sheet.data.values.lvl.level,4)
  }
  assert.ok(!requests.some(r=>r==='PATCH /sessions/table/encounter'))
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('experience-finished',1400)
  assert.equal(writes.length,3)
}
