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
  const writes=()=>requests.filter(r=>r==='PATCH /char/runner/data').length
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/runner')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('red-summary',1900)
  const start=writes()
  assert.equal((await change(42,204))['values.health.current'],39)
  assert.equal((await change(344,202))['values.health.current'],40)
  await tap(341,102)
  await capture('red-sections')
  await tap(156,438)
  await capture('red-link-net')
  await tap(341,102)
  await capture('red-sections-again')
  await tap(109,269)
  await tap(126,242)
  await capture('red-trained')
  await tap(250,345)
  await capture('red-skill-details')
  await page.keyboard.press('Escape')
  await wait(550)
  await tap(43,101)
  await capture('red-summary-returned')
  await tap(273,811)
  await capture('red-progression')
  await tap(38,102)
  await tap(106,816)
  await capture('red-wallet')
  assert.equal(writes(),start+2)
}
