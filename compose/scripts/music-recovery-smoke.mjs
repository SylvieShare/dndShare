import assert from 'node:assert/strict'

// Verify actual media state and clock, not just a successful response.
export async function checkScreenRecovery(page,url,capture,endpoint,state) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const projection=url+'api/public/sessions/DEMO/presentation/music'
  await page.route(projection,route=>route.fulfill({status:503,json:{}}),{times:1})
  await page.waitForResponse(r=>r.url()===projection && r.status()===503,{timeout:6500})
  await page.waitForFunction(()=>window.channels.every(a=>a.paused),null,{timeout:900})
  await capture('music-screen-reconnecting',120)
  const count=await page.evaluate(()=>window.channels.length)
  await page.waitForFunction(n=>window.channels.length>n && !window.channels.at(-1).paused &&
    window.channels.at(-1).volume>0,count,{timeout:5000})
  const remote=await (await page.request.get(projection)).json()
  const offset=remote.positionSec+(remote.serverTime-remote.syncedAt)/1000
  assert.ok(Math.abs((await page.evaluate(()=>window.channels.at(-1).currentTime))-offset)<1.5)
  await capture('music-screen-recovered',200)
  const control=async playing=>{
    const notified=page.waitForResponse(r=>r.url()===projection && r.status()===200,{timeout:1900})
    const change=await page.request.put(endpoint,{data:{...state,playing,positionSec:9}})
    assert.equal(change.status(),204)
    await notified
  }
  await control(false)
  await page.waitForFunction(()=>window.channels.every(a=>a.paused),null,{timeout:1000})
  await control(true)
  await page.waitForFunction(()=>window.channels.at(-1).currentTime>=9 && !window.channels.at(-1).paused,null,{timeout:1600})
}
