import assert from 'node:assert/strict'

// All writes in this test go to an ephemeral loopback map.
export async function sceneSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  // Use one verified GLB at two addresses so only the selected tier changes.
  const detailed=[],light=[]
  page.on('request',req=>{
    const address=new URL(req.url())
    if(address.pathname.startsWith('/api/maps/models/') && address.pathname.endsWith('/lod'))light.push(req.url())
  })
  await page.route(url+'api/maps/models',async route=>{
    const response=await route.fetch()
    const rows=await response.json()
    for(const row of rows) if(row.lodUrl)row.renderUrl=row.lodUrl.replace('/lod?','/render?')
    await route.fulfill({response,json:rows})
  })
  await page.route('**/api/maps/models/*/render?*',async route=>{
    const address=route.request().url()
    detailed.push(address)
    const response=await route.fetch({url:address.replace('/render?','/lod?')})
    assert.ok(response.ok())
    await route.fulfill({response})
  })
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
  await tap(39,171)
  await tap(85,341)
  await capture("map-prop-placing")
  const prop = page.waitForResponse(r => r.url().endsWith('/files/props/barrel-closed.glb'),{timeout:8000})
  await tap(256,510)
  await capture('map-props')
  assert.ok((await prop).ok())
  await tap(300,876)
  await tap(300,876)
  await capture('map-scene')
  assert.ok(requests.some(r=>r.endsWith('00000000-0000-0000-0000-000000000023/lod')))
  // Only the quantized, meshopt-compressed GLB has a bright red material in this fixture.
  async function renderedPixels() {
    const snapshot=(await page.screenshot()).toString('base64')
    return await page.evaluate(async encoded=>{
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
  }
  assert.ok(await renderedPixels()>150,'Compressed GLB was not rendered')
  await tap(216,814)
  await page.mouse.move(150,580)
  await page.mouse.down()
  await page.mouse.move(282,552,{steps:10})
  await page.mouse.up()
  await capture('map-orbit')
  assert.equal(writes(),before)
  const result=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===url+'api/maps/library',{timeout:8000})
  await tap(253,32)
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
  // Reload in a fresh Wasm process. Reading the same private GLB must not require another download.
  const geometry = () => requests.filter(r=>r.startsWith('GET /maps/models/')&&r.endsWith('/lod')).length
  const loaded = geometry()
  await capture('map-cached-3d',1100)
  assert.equal(geometry(),loaded)
  assert.ok(await renderedPixels()>150,'Reloaded private GLB was not rendered')
  const cached=await page.evaluate(()=>new Promise((resolve,reject)=>{
    const db=indexedDB.open('dndshare-compose',1)
    db.onerror=()=>reject(db.error)
    db.onsuccess=()=>{
      const rows=db.result.transaction('records').objectStore('records').getAllKeys()
      rows.onsuccess=()=>{db.result.close();resolve(rows.result)}
      rows.onerror=()=>reject(rows.error)
    }
  }))
  assert.ok(cached.some(key=>String(key).startsWith('account:7:art:v1:m:')))
  assert.deepEqual(detailed,[])
  const initialLight=light.slice()
  assert.ok(initialLight.length>0)
  for(let i=0;i<10 && !detailed.length;i++)await tap(300,876)
  await capture('map-detailed',850)
  assert.ok(detailed.some(address=>address.includes('00000000-0000-0000-0000-000000000023/render?')))
  assert.equal(writes(),before+1)
  await tap(256,876)
  await capture('map-detail-reset')
  assert.deepEqual(light,initialLight)
  const recent = requests.length
  await page.goto(url+'#/map-screen/DEMO')
  await capture('map-public',1500)
  await capture('map-public-3d',1200)
  const publicCalls = requests.slice(recent)
  assert.ok(publicCalls.includes('GET /public/sessions/DEMO/map-models'))
  assert.ok(publicCalls.some(r=>r.startsWith('GET /public/sessions/DEMO/map-models/')&&r.endsWith('/lod')))
  assert.ok(!publicCalls.some(r=>r.startsWith('GET /maps/models')))
}
