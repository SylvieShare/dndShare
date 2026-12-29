import assert from 'node:assert/strict'

export async function revokedResourceSmoke(page,url,capture){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/hero'
  await page.setViewportSize({width:390,height:915})
  const packets=[]
  await page.route(endpoint+'/sessions',route=>packets.length
    ?route.fulfill({json:{sessions:[]}}):route.continue())
  await page.route(endpoint+'/data',route=>{
    if(route.request().method()!=='PATCH')return route.continue()
    packets.push(route.request().postDataJSON())
    if(packets.length===1)return route.fulfill({status:403,json:{}})
    return route.continue()
  })
  const ready=page.waitForResponse(r=>r.url()===endpoint+'/sessions'&&r.ok())
  await page.goto(url+'#/char/hero?tab=abilities&session=table')
  await ready
  await page.waitForTimeout(1700)
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(700)}
  await tap(119,308)
  await capture('resource-denied',1700)
  await tap(75,220)
  await capture('resource-compare')
  await tap(230,550)
  await capture('resource-review')
  assert.equal(packets.length,1)
  await tap(276,551)
  await capture('resource-detached',1400)
  assert.equal(packets.length,2)
  assert.notEqual(packets[1].mutationId,packets[0].mutationId)
  assert.deepEqual(packets[1].patches,packets[0].patches)
  assert.equal(packets[1].metadata?.length??0,0)
  assert.equal((await (await page.request.get(endpoint)).json()).data.values.resources[0].value,3)
}
