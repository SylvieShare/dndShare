import assert from 'node:assert/strict'

// A small local canvas is the test upload. These mutations must never target a user's session.
export async function atlasSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(410)
  }
  async function patch(endpoint,action) {
    const wait = page.waitForResponse(r=>r.request().method()==='PATCH' &&
      r.url().startsWith(url+'api/sessions/table/'+endpoint+'/'), {timeout:8000})
    await action()
    const result = await wait
    assert.ok(result.ok())
    await page.waitForTimeout(320)
    return result.request().postDataJSON().patches[0]
  }
  await tap(168,142)
  await page.waitForTimeout(500)
  await tap(139,259)
  const visibility=await patch('maps',()=>tap(276,479))
  assert.deepEqual(visibility.path,['state','defaultVisibility'])
  assert.equal(visibility.value,'visible')
  await tap(50,259)
  await capture('tactical-tokens')
  const hidden=await patch('maps',()=>tap(190,642))
  assert.equal(hidden.path.at(-1),'hidden')
  assert.equal(hidden.value,true)
  await tap(221,142)
  await capture('atlas-empty',700)
  assert.ok(requests.includes('GET /sessions/table/global-maps'))
  await tap(196,574)
  await tap(132,411)
  await page.keyboard.type('Test coast',{delay:40})
  await capture('atlas-create',450)
  const buffer=Buffer.from(await page.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=1280
    canvas.height=900
    const p=canvas.getContext('2d')
    p.fillStyle='#324962'
    p.fillRect(0,0,canvas.width,canvas.height)
    p.strokeStyle='#7795b1'
    for(let i=0;i<8;i++){
      p.beginPath()
      p.ellipse(670,450,460+i*22,260+i*21,-0.23,0,2*Math.PI)
      p.stroke()
      if(!i){p.fillStyle='#d5b888';p.fill()}
    }
    p.font="42px Georgia"
    p.fillStyle='#473526'
    p.fillText('Порт',290,470)
    p.fillText('Башня',813,340)
    return canvas.toDataURL('image/png').split(',')[1]
  }),'base64')
  const choose=page.waitForEvent('filechooser',{timeout:8000})
  await page.waitForTimeout(350)
  await page.mouse.click(271,552,{delay:90})
  const picked=await choose.catch(async error=>{await capture('chooser-error',0);throw error})
  await picked.setFiles({name:'coast.png',mimeType:'image/png',buffer})
  await page.waitForTimeout(1200)
  assert.ok(requests.includes('POST /sessions/table/global-maps'))
  await tap(65,244)
  await tap(134,393)
  await page.keyboard.type('Road',{delay:40})
  const route=await patch('global-maps',()=>tap(105,555))
  assert.equal(route.value.name,'Road')
  for(const [name,x,y] of [['Harbor',107,616],['Tower',269,570]]) {
    await tap(157,245)
    await tap(x,y)
    await tap(141,345)
    await page.keyboard.type(name,{delay:40})
    const point=await patch('global-maps',()=>tap(269,624))
    assert.equal(point.path[2],'points')
    assert.equal(point.value.name,name)
    assert.ok(point.value.x>0 && point.value.x<1)
  }
  await capture('atlas-route')
  const moved=await patch('global-maps',async()=>{
    await page.mouse.move(107,605)
    await page.mouse.down()
    await page.waitForTimeout(740)
    await page.mouse.move(169,590,{steps:18})
    await page.waitForTimeout(170)
    await page.mouse.up()
  })
  assert.equal(moved.value.name,'Harbor')
  assert.ok(moved.value.x>.37)
  await capture('atlas-moved')
}
