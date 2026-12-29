import assert from 'node:assert/strict'

// All writes belong to a fresh loopback character. Verify target field, approvals and role navigation.
export async function redSurfaceSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/runner/data'
  const wait=ms=>page.waitForTimeout(ms)
  async function tap(x,y){
    await page.mouse.click(x,y,{delay:70})
    await wait(650)
  }
  async function change(x,y){
    const done=page.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===endpoint,{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    assert.ok(body.mutationId)
    await wait(550)
    return Object.fromEntries(body.patches.map(row=>[row.path.join('.'),row.value]))
  }
  // The sheet is drawn on a canvas. Check coral selection marks rather than
  // treating a successful click or a screenshot filename as evidence of navigation.
  async function selected(name,x,y,width,height) {
    const shot=await page.screenshot({clip:{x,y,width,height}})
    const coral=await page.evaluate(async data=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.naturalWidth
      canvas.height=image.naturalHeight
      const context=canvas.getContext('2d')
      context.drawImage(image,0,0)
      const pixels=context.getImageData(0,0,canvas.width,canvas.height).data
      let count=0
      for(let i=0;i<pixels.length;i+=4)
        if(pixels[i]>180 && pixels[i]-pixels[i+1]>80 && pixels[i]-pixels[i+2]>65) count++
      return count
    },shot.toString('base64'))
    assert.ok(coral>8,'Expected selected '+name+' in the RED sheet')
  }
  const writes=()=>requests.filter(r=>r==='PATCH /char/runner/data').length
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===url+'api/char/runner'&&r.ok(),{timeout:17000})
  await page.goto(url+'#/char/runner')
  await ready
  await page.waitForSelector('canvas')
  await capture('red-summary',1900)
  assert.ok(page.url().endsWith('#/char/runner'))
  const start=writes()
  assert.equal((await change(42,204))['values.health.current'],39)
  assert.equal((await change(344,202))['values.health.current'],40)
  await tap(341,102)
  await capture('red-sections')
  await tap(156,390)
  await capture('red-link-net')
  await tap(341,102)
  await capture('red-sections-again')
  await selected('Network',339,382,22,22)
  await tap(109,230)
  await capture('red-skills-all')
  await selected('Skills',89,89,60,32)
  await tap(126,225)
  await capture('red-trained')
  await selected('Trained',81,211,95,28)
  const details=()=>page.screenshot({clip:{x:60,y:395,width:230,height:115}})
  const list=await details()
  await tap(92,324)
  await capture('red-skill-details')
  assert.ok(!list.equals(await details()),'Skill details did not open')
  await page.keyboard.press('Escape')
  await wait(550)
  assert.ok(list.equals(await details()),'Skill details did not close')
  await tap(43,101)
  await capture('red-summary-returned')
  await selected('Summary',12,86,60,35)
  await tap(273,811)
  await capture('red-progression')
  await tap(38,102)
  await tap(106,816)
  await capture('red-wallet')
  await selected('Items',235,85,70,37)
  assert.equal(writes(),start+2)
}
