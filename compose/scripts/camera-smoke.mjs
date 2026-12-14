import assert from 'node:assert/strict'

// One GM and a separate player screen. Only the local ephemeral fixture receives the saved view.
export async function cameraSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(490)
  }
  await tap(168,142)
  await tap(78,374)
  await page.waitForTimeout(800)
  await tap(96,879)
  await tap(330,879)
  await tap(331,367)
  await tap(129,363)
  await page.keyboard.type('Test',{delay:50})
  const save=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===url+'api/sessions/table/maps/copy',{timeout:8500})
  await tap(125,416)
  const patch=(await save).request().postDataJSON().patches[0]
  assert.deepEqual(patch.path,['document','cameras'])
  const camera=patch.value[0]
  assert.equal(camera.name,'Test')
  assert.ok(camera.view.position[2]>camera.view.target[2])
  assert.ok(camera.view.aspect>0.25 && camera.view.aspect<1)
  await capture('camera-saved')
  await tap(323,368)
  await capture('camera-list')
  const viewer=await page.context().browser().newPage({viewport:{width:834,height:1100}})
  try {
    await viewer.goto(url+'#/map-screen/DEMO')
    await viewer.waitForSelector('canvas')
    await viewer.waitForTimeout(1650)
    assert.ok(requests.includes('GET /public/sessions/DEMO/map-events'))
    assert.ok(requests.includes('GET /sessions/table/map-events'))
    const next=viewer.waitForResponse(r=>r.url()===url+'api/public/sessions/DEMO/map',{timeout:2750})
    const geometry=viewer.waitForResponse(r=>r.url().startsWith(url+'api/public/sessions/DEMO/map-models/')&&r.url().includes('/lod?'),{timeout:8000})
    const broadcast=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url()===url+'api/sessions/table/map-display',{timeout:8000})
    await tap(171,526)
    const [sent,updated,mesh]=await Promise.all([broadcast,next,geometry])
    assert.ok(sent.ok()&&mesh.ok())
    const body=sent.request().postDataJSON()
    assert.equal(body.camera.sceneId,camera.id)
    assert.equal(body.visible,true)
    assert.equal(body.mapId,'copy')
    assert.deepEqual(body.camera.view,camera.view)
    assert.deepEqual((await updated.json()).display.camera.view,camera.view)
    await viewer.waitForTimeout(900)
    await viewer.screenshot({path:'build/smoke/camera-player.png'})
  } finally {await viewer.close()}
}
