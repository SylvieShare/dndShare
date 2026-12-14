import assert from 'node:assert/strict'

// Break the stream after one valid update and an invalid sequence.
// The second connection uses the fixture's real long-lived SSE endpoint.
export async function reconnectSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:834,height:1100})
  await page.goto(url+'#/account')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1400)
  const endpoint=url+'api/sessions/table/live'
  const pattern=endpoint+'*'
  const paths=[]
  const intercept=async route=>{
    paths.push(route.request().url())
    if (paths.length!==1) return route.continue()
    const frame={
      roster:{sequence:1,fromSequence:0,data:[],patches:[]},
      chronicle:{baseline:[{id:52,action:'Встреча'}],events:[{id:53,action:'У причала'}],updates:[]},
    }
    const gap={
      roster:{sequence:4,fromSequence:3,patches:[]},
      chronicle:{events:[{id:99,action:'Не принято'}]},
    }
    return route.fulfill({status:200,contentType:'text/event-stream',
      body:[frame,gap].map(row=>'event: update\ndata: '+JSON.stringify(row)+'\n\n').join('')})
  }
  await page.route(pattern,intercept)
  const before=requests.length
  try {
    await page.goto(url+'#/sessions/table')
    await capture('session-offline',1450)
    for (let i=0;i<60 && paths.length<2;i++) await page.waitForTimeout(100)
    assert.deepEqual(paths,[endpoint,endpoint+'?after=53'])
    await capture('session-reconnected',1250)
    const calls=requests.slice(before)
    assert.ok(calls.filter(s=>s==='GET /sessions/table').length>=2,'session access must be rechecked')
    assert.ok(!calls.some(s=>!s.startsWith('GET ')),'no mutations on reconnect')
    await page.goto(url+'#/account')
    await page.waitForTimeout(650)
  } finally {await page.unroute(pattern,intercept)}
}
