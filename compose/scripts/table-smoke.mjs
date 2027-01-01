import assert from 'node:assert/strict'

export async function tableSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1100,height:850})
  await page.goto(url+'#/sessions/table')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('table-entry',2200)
  async function tap(x,y){
    await page.mouse.click(x,y,{delay:70})
    await page.waitForTimeout(620)
  }
  await tap(149,93)
  await capture('table-host',1450)
  await tap(958,160)
  await capture('table-settings')
  await tap(380,479)
  await tap(764,362)
  await capture('table-calibration')
  const workspace=page.url()
  const opened=page.context().waitForEvent('page',{timeout:8000})
  await tap(362,650)
  const popup=await opened
  try {
    await popup.waitForURL(url+'map-screen/DEMO')
    assert.ok(await popup.evaluate(()=>window.opener===null))
    assert.equal(page.url(),workspace,'Master workspace changed when opening the table')
  } finally {await popup.close()}
  if(page.context().browser().browserType().name()==='chromium'){
    await page.context().grantPermissions(['clipboard-read','clipboard-write'],{origin:new URL(url).origin})
    await page.bringToFront()
    await tap(503,650)
    assert.equal(await page.evaluate(()=>navigator.clipboard.readText()),url+'map-screen/DEMO')
  }
  await tap(647,416)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('20',{delay:40})
  await tap(393,476)
  const viewer=await page.context().browser().newPage({viewport:{width:900,height:600}})
  const errors=[]
  viewer.on('pageerror',err=>errors.push(err.message))
  const api=url+'api/public/sessions/DEMO/map'
  try {
    await viewer.goto(url+'#/map-screen/DEMO')
    await viewer.waitForSelector('canvas')
    await viewer.waitForTimeout(2200)
    const display=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url()===url+'api/sessions/table/map-display',{timeout:8500})
    const update=viewer.waitForResponse(r=>r.url()===api && r.ok(),{timeout:8000})
    await tap(737,720)
    const saved=await display
    assert.ok(saved.ok())
    const {camera}=saved.request().postDataJSON()
    assert.deepEqual(camera,{rotation:90,fit:false,x:7,y:5,cellPixels:60})
    assert.deepEqual((await (await update).json()).display.camera,camera)
    await viewer.waitForTimeout(1100)
    await viewer.screenshot({path:'build/smoke/table-player.png'})
    const sample=async()=>viewer.evaluate(async png=>{
      const image=new Image()
      image.src='data:image/png;base64,'+png
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width;canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,canvas.width,canvas.height).data
      let x=0,y=0,n=0,lit=0
      for(let i=0;i<pixels.length;i+=4){
        if(pixels[i]||pixels[i+1]||pixels[i+2])lit++
        if(pixels[i]===72&&pixels[i+1]===221&&pixels[i+2]===135){
          x+=i/4%canvas.width;y+=Math.floor(i/4/canvas.width);n++
        }
      }
      return {x:x/n,y:y/n,n,lit}
    },(await viewer.screenshot()).toString('base64'))
    const token=await sample()
    assert.ok(token.n>1500 && Math.abs(token.x-420)<1 && Math.abs(token.y-150)<1,JSON.stringify(token))
    await viewer.mouse.move(400,200)
    await viewer.mouse.down()
    await viewer.mouse.move(286,263,{steps:10})
    await viewer.mouse.up()
    await viewer.waitForTimeout(380)
    const stationary=await sample()
    assert.equal(stationary.x,token.x)
    assert.equal(stationary.y,token.y)
    await viewer.mouse.click(815,556)
    await viewer.waitForFunction(()=>!!document.fullscreenElement,null,{timeout:3500})
    await viewer.evaluate(()=>document.exitFullscreen())
    await viewer.waitForTimeout(2900)
    const hidden=viewer.waitForResponse(r=>r.url()===api && r.ok(),{timeout:8000})
    const updateDisplay=async (visible,revision)=> {
      const result=await page.request.put(url+'api/sessions/table/map-display',{data:{mapId:'copy',camera,visible,revision}})
      assert.ok(result.ok())
      return (await result.json()).revision
    }
    const rev=await updateDisplay(false,(await saved.json()).revision)
    assert.equal((await (await hidden).json()).map,null)
    await viewer.waitForTimeout(650)
    await viewer.screenshot({path:'build/smoke/table-hidden.png'})
    assert.equal((await sample()).lit,0)
    const restored=viewer.waitForResponse(r=>r.url()===api && r.ok(),{timeout:8000})
    const next=await updateDisplay(true,rev)
    await restored
    await viewer.waitForTimeout(1100)
    assert.equal((await sample()).n,token.n)
    // A failed refresh must clear the old map, even while the next GET is pending.
    const unavailable=route=>route.fulfill({status:503,json:{}})
    await viewer.route(api,unavailable)
    const failed=viewer.waitForResponse(r=>r.url()===api && r.status()===503,{timeout:7000})
    await updateDisplay(true,next)
    await failed
    await viewer.waitForTimeout(1100)
    await viewer.screenshot({path:'build/smoke/table-disconnected.png'})
    assert.equal((await sample()).n,0)
    await viewer.unroute(api,unavailable)
    const recovered=await viewer.waitForResponse(r=>r.url()===api && r.ok(),{timeout:8000})
    assert.equal((await recovered.json()).display.visible,true)
    await viewer.waitForTimeout(1100)
    assert.equal((await sample()).n,token.n)
    const catalogues=()=>requests.filter(r=>r==='GET /public/sessions/DEMO/map-models').length
    const initial=catalogues()
    assert.ok(initial>0)
    const shifted=async route=>{
      const response=await route.fetch()
      const frame=await response.json()
      frame.map.revision++
      frame.map.state.tokens[0].x+=1
      await route.fulfill({response,json:frame})
    }
    await viewer.route(api,shifted)
    const moved=viewer.waitForResponse(r=>r.url()===api && r.ok(),{timeout:8000})
    await updateDisplay(true,(await recovered.json()).display.revision)
    await moved
    await viewer.waitForTimeout(1000)
    const position=await sample()
    assert.ok(Math.abs(position.y-token.y-60)<1,JSON.stringify(position))
    assert.equal(catalogues(),initial,'A token move reloaded the catalogue')
    assert.ok(requests.includes('GET /public/sessions/DEMO/map-events'))
    assert.deepEqual(errors,[])
  } finally {await viewer.close()}
}
