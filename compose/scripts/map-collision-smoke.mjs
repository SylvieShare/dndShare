import assert from 'node:assert/strict'

export async function mapCollisionSmoke(page,url,capture) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/sessions/table/maps'
  const read=async()=> (await (await page.request.get(endpoint)).json()).maps.find(row=>row.id==='copy')
  const sent=[]
  page.on('request',r=>{
    if(r.method()==='PATCH' && r.url()===endpoint+'/copy') sent.push(r.postDataJSON())
  })
  const tap=async(x,y)=>{
    await page.mouse.click(x,y,{delay:75})
    await page.waitForTimeout(410)
  }
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table?view=maps')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2400)
  await tap(139,259)
  const baseVersion=(await read()).revision
  const path=['state','defaultVisibility']
  const peer=await page.request.patch(endpoint+'/copy',{data:{baseVersion,mutationId:'other-window',
    patches:[{op:'set',path,value:'explored'}]}})
  assert.equal(peer.status(),200)
  await tap(276,479)
  await capture('map-collision')
  assert.equal(sent.length,1)
  assert.equal(sent[0].baseVersion,baseVersion)
  assert.equal(sent[0].patches[0].value,'visible')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('map-collision-restored',2400)
  assert.equal(sent.length,1)
  assert.equal((await read()).state.defaultVisibility,'explored')
  await tap(182,503)
  await capture('map-collision-confirm')
  assert.equal(sent.length,1)
  await tap(321,883)
  await capture('map-collision-resolved')
  assert.equal(sent.length,2)
  assert.equal(sent[1].baseVersion,baseVersion+1)
  assert.notEqual(sent[0].mutationId,sent[1].mutationId)
  assert.deepEqual(sent[1].patches,sent[0].patches)
  assert.equal((await read()).state.defaultVisibility,'visible')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2100)
  assert.equal(sent.length,2)
}
