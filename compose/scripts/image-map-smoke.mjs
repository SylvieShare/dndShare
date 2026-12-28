import assert from 'node:assert/strict'

// A saturated source reveals even faint seams when a hidden part of the image reaches the screen.
export async function imageMapSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table?view=maps')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1850)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(490)
  }
  async function submit(method,path,x,y) {
    const done=page.waitForResponse(r=>r.request().method()===method && r.url()===url+'api/'+path,{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  const buffer=Buffer.from(await page.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=960
    canvas.height=600
    const c=canvas.getContext('2d')
    c.fillStyle='#08cf67'
    c.fillRect(0,0,960,600)
    c.fillStyle='#006747'
    for(let i=0;i<960;i+=40){c.fillRect(i,0,1,600);c.fillRect(0,i,960,1)}
    return canvas.toDataURL('image/png').split(',')[1]
  }),'base64')
  await page.waitForTimeout(1100)
  await tap(59,201)
  await tap(96,248)
  await tap(223,882)
  await capture('image-map-create')
  await tap(125,357)
  await page.keyboard.type('Testmap',{delay:30})
  const choose=page.waitForEvent('filechooser',{timeout:8000})
  await page.waitForTimeout(350)
  await page.mouse.click(131,413,{delay:90})
  const picked=await choose.catch(async error=>{await capture('chooser-error',0);throw error})
  await picked.setFiles({name:'board.png',mimeType:'image/png',buffer})
  await capture('image-map-preview')
  const body=await submit('POST','sessions/table/map-images',282,709)
  assert.equal(body.width,24)
  assert.equal(body.name,'Testmap')
  await capture('image-map-gm')
  const overlay = await page.context().browser().newPage({viewport:{width:390,height:915}})
  const opened = requests.length
  try {
    await overlay.goto(url+'#/map-screen/FLAT')
    await overlay.waitForSelector('canvas')
    await overlay.waitForTimeout(1450)
    assert.ok(requests.slice(opened).includes('GET /public/sessions/FLAT/map'))
    assert.ok(!requests.slice(opened).includes('GET /public/sessions/FLAT/map-images/flat'))
  } finally { await overlay.close() }
  await tap(300,259)
  await tap(119,349)
  await page.keyboard.type('Test',{delay:30})
  await tap(274,429)
  await tap(118,547)
  await tap(55,530)
  const zone=await submit('PATCH','sessions/table/maps/flat',145,627)
  assert.equal(zone.patches.length,2)
  assert.deepEqual(zone.patches[1].path,['state','zones'])
  const shape=zone.patches[0].value
  assert.equal(zone.patches[1].value[shape.id],'visible')
  assert.deepEqual(shape.rects,[{x:2,y:2,width:7,height:8}])
  await capture('image-map-zone')
  await tap(235,258)
  await tap(141,304)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('40.5',{delay:45})
  const grid=await submit('PATCH','sessions/table/maps/flat',125,535)
  assert.equal(grid.patches[0].value.cellPixels,40.5)
  assert.equal(grid.patches[0].value.id,body.imageId)
  const recent=requests.length
  await page.goto(url+'#/map-screen/FLAT')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('image-map-player',1800)
  assert.ok(requests.slice(recent).includes('GET /public/sessions/FLAT/map-images/flat'))
  assert.ok(!requests.slice(recent).some(r=>r.includes('/sessions/table/map-images/')))
  const snapshot=(await page.screenshot()).toString('base64')
  const counts=await page.evaluate(async encoded=>{
    const image=new Image()
    image.src='data:image/png;base64,'+encoded
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const c=canvas.getContext('2d')
    c.drawImage(image,0,0)
    const data=c.getImageData(0,0,canvas.width,canvas.height).data
    let visible=0,hidden=0
    const cell=Math.min((canvas.width-40)/24,(canvas.height-40)/15)
    const left=(canvas.width-24*cell)/2,top=(canvas.height-15*cell)/2
    for (let y=0;y<canvas.height;y++) for(let x=0;x<canvas.width;x++) {
      const i=(y*canvas.width+x)*4
      if(data[i+1]<=data[i]+6 || data[i+1]<=data[i+2]+4)continue
      if(x>=Math.floor(left+2*cell)&&x<Math.ceil(left+9*cell)&&
         y>=Math.floor(top+2*cell)&&y<Math.ceil(top+10*cell))visible++
      else hidden++
    }
    return {visible,hidden}
  },snapshot)
  assert.ok(counts.visible>9000)
  assert.equal(counts.hidden,0,'Color from a hidden area reached the public canvas')
}
