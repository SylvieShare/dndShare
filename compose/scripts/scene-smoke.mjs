import assert from 'node:assert/strict'

// All writes in this test go to an ephemeral loopback map.
export async function sceneSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/maps/editor/library')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1800)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(350)
  }
  const writes = () => requests.filter(s => s === 'PATCH /maps/library').length
  const before = writes()
  await tap(135,166)
  await tap(200,418)
  await tap(230,540)
  await capture('map-props')
  const prop = page.waitForResponse(r => r.url().endsWith('/files/props/barrel-closed.glb'),{timeout:8000})
  await tap(97,879)
  assert.ok((await prop).ok())
  await tap(331,879)
  await tap(331,879)
  await capture('map-scene')
  assert.ok(requests.some(r=>r.endsWith('00000000-0000-0000-0000-000000000023/lod')))
  // Only the quantized, meshopt-compressed GLB has a bright red material in this fixture.
  const snapshot=(await page.screenshot()).toString('base64')
  const redCount=await page.evaluate(async encoded=>{
    const image=new Image()
    image.src='data:image/png;base64,'+encoded
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const context=canvas.getContext('2d')
    context.drawImage(image,0,0)
    const pixels=context.getImageData(0,320,canvas.width,510).data
    let count=0
    for(let i=0;i<pixels.length;i+=4) if(pixels[i]>120&&pixels[i+1]<24&&pixels[i+2]<24)count++
    return count
  },snapshot)
  assert.ok(redCount>150,'Compressed GLB was not rendered')
  await tap(130,879)
  await page.mouse.move(150,580)
  await page.mouse.down()
  await page.mouse.move(282,552,{steps:10})
  await page.mouse.up()
  await capture('map-orbit')
  assert.equal(writes(),before)
  const result=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===url+'api/maps/library',{timeout:8000})
  await tap(331,105)
  const response=await result
  assert.ok(response.ok())
  const changes = response.request().postDataJSON().patches
  assert.equal(changes.length,1)
  assert.equal(changes[0].op,'insert')
  assert.equal(changes[0].path[1],'objects')
  assert.equal(changes[0].value.kind,'barrel')
  assert.equal(changes[0].value.placement.point,0)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('map-reopened',1800)
  assert.equal(writes(),before+1)
  const recent = requests.length
  await page.goto(url+'#/map-screen/DEMO')
  await capture('map-public',1500)
  await tap(96,879)
  await capture('map-public-3d',1200)
  const publicCalls = requests.slice(recent)
  assert.ok(publicCalls.includes('GET /public/sessions/DEMO/map-models'))
  assert.ok(publicCalls.some(r=>r.startsWith('GET /public/sessions/DEMO/map-models/')&&r.endsWith('/lod')))
  assert.ok(!publicCalls.some(r=>r.startsWith('GET /maps/models')))
}
