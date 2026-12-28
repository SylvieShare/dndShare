import assert from 'node:assert/strict'

export async function worldSceneSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const base=url+'#/sessions/table'
  const port=base+'?view=locations&location=41'
  const start=requests.length
  await page.setViewportSize({width:1440,height:1120})
  await page.goto(port)
  const loaded=Promise.all(['world','materials'].map(path=>
    page.waitForResponse(r=>r.url()===url+'api/sessions/table/'+path && r.ok(),{timeout:10000})))
  await page.reload()
  await page.waitForSelector('canvas')
  await loaded
  await capture('world-scene-port',1800)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:55})
    await page.waitForTimeout(650)
  }
  async function openScene() {
    const ready=page.waitForResponse(r=>r.url()===url+'api/sessions/table/scenes/11/block-graph' && r.ok(),{timeout:8000})
    await tap(980,979)
    await ready
    await page.waitForURL(base,{timeout:6000})
    await capture('world-scene-graph')
  }
  await openScene()
  await tap(1242,260)
  await page.waitForURL(port,{timeout:6000})
  await capture('world-scene-return')
  await openScene()
  await tap(576,406)
  await capture('world-scene-block')
  await tap(550,496)
  await page.waitForURL(base+'?view=npcs&npc=53',{timeout:6000})
  await capture('world-scene-person')
  await tap(831,116)
  await page.waitForURL(port,{timeout:6000})
  await capture('world-scene-trail')
  await openScene()
  await page.setViewportSize({width:390,height:844})
  await capture('world-scene-compact')
  await tap(258,202)
  await page.waitForURL(port,{timeout:6000})
  await capture('world-scene-compact-return')
  assert.deepEqual(requests.slice(start).filter(r=>/^(PATCH|POST|DELETE|PUT) \/sessions\/table\//.test(r)),[])
}
