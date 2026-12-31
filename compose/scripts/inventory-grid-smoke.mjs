import assert from 'node:assert/strict'

// Use the real pointer path and inspect the persisted document, not just its grid.
export async function inventoryGridSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/hero'
  let phase='initial'
  page.on('pageerror',error=>console.error('Inventory grid',phase,error.message,error.stack?.slice(0,3200)))
  const start=requests.length
  const read=async()=> (await (await page.request.get(endpoint,{maxRetries:1,failOnStatusCode:true})).json()).data.values.items
  const slots=model=>Object.fromEntries(model.sections.map(s=>[s.id,s.slots]))
  const entries=model=>model.sections.flatMap(s=>s.items).sort((a,b)=>a.uid.localeCompare(b.uid))
  const original=await read()
  async function open(width){
    phase='resize to '+width
    await page.setViewportSize({width,height:1100})
    phase='open at '+width
    const loaded=page.waitForResponse(r=>r.url()===endpoint && r.ok())
    if(page.url()===url+'#/char/hero?tab=inventory')await page.reload()
    else await page.goto(url+'#/char/hero?tab=inventory')
    await loaded
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1700)
  }
  async function move(x,y,endX,endY,resize){
    phase='pickup '+x+','+y
    await page.mouse.move(x,y)
    await page.mouse.down()
    await page.waitForTimeout(620)
    if(resize){
      phase='resize during drag'
      await page.setViewportSize({width:resize,height:1100})
      await page.waitForTimeout(350)
    }
    phase='move '+endX+','+endY
    await page.mouse.move(endX,endY,{steps:10})
    await capture(resize?'bag-resize-held':'bag-other-section',260)
    const saved=page.waitForResponse(r=>r.url()===endpoint+'/data' && r.request().method()==='PATCH',{timeout:8500})
    phase='release '+endX+','+endY
    await page.mouse.up()
    assert.ok((await saved).ok())
    await page.waitForTimeout(800)
    if(endX===775)await capture('bag-hover-before-resize',100)
    const model=await read()
    assert.deepEqual(entries(model),entries(original))
    return slots(model)
  }
  await open(834)
  await capture('bag-tablet-before')
  assert.deepEqual(await move(56,373,775,620),{bag:{rope:1},case:{chalk:8}})
  await open(390)
  await capture('bag-phone-restored')
  assert.deepEqual(slots(await read()),{bag:{rope:1},case:{chalk:8}})
  assert.deepEqual(await move(149,375,57,808),{bag:{chalk:1},case:{rope:8}})
  assert.deepEqual(await move(149,375,310,505,500),{bag:{chalk:6},case:{rope:8}})
  await open(834)
  await capture('bag-tablet-restored')
  assert.deepEqual(slots(await read()),{bag:{chalk:6},case:{rope:8}})
  assert.equal(requests.slice(start).filter(r=>r==='PATCH /char/hero/data').length,3)
  console.log('Tablet 9 columns, phone swap and resize during drag verified')
}
