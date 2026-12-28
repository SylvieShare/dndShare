import assert from 'node:assert/strict'

// Both editors use the same origin and IndexedDB. Delay only the response after
// the fixture has already committed it, just as on a flaky connection.
export async function queueSmoke(page,url,capture) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const target=url+'#/char/concurrent'
  const endpoint=url+'api/char/concurrent/data'
  const size={width:390,height:915}
  const sibling=await page.context().newPage()
  const errors=[]
  sibling.on('pageerror',e=>errors.push(e.message))
  const first=Promise.withResolvers()
  const second=Promise.withResolvers()
  const releaseFirst=Promise.withResolvers()
  const releaseSecond=Promise.withResolvers()
  const packets=[]
  const hold=async (route,received,gate)=>{
    const payload=route.request().postData()
    const result=await route.fetch()
    packets.push(payload)
    received.resolve({status:result.status(),body:JSON.parse(payload)})
    await gate.promise
    await route.fulfill({response:result})
  }
  const paused=route=>hold(route,first,releaseFirst)
  const later=route=>hold(route,second,releaseSecond)
  async function check(expected) {
    let last
    for(let i=0;i<60;i++) {
      last=await concurrentSheetState(page)
      if(Object.entries(expected).every(([key,v])=>v===last[key])) return
      await page.waitForTimeout(100)
    }
    assert.fail(JSON.stringify({expected,last}))
  }
  async function packet(task) {
    let timer
    try {
      const result=await Promise.race([task.promise,new Promise((_,fail)=>{
        timer=setTimeout(()=>fail(new Error('No queued edit arrived')),8000)
      })])
      assert.equal(result.status,200)
      return result.body
    } finally {clearTimeout(timer)}
  }
  try {
    await page.setViewportSize(size)
    const ready=page.waitForResponse(r=>r.url()===url+'api/char/concurrent/sessions'&&r.ok(),{timeout:15000})
    await page.goto(target)
    await (await ready).finished()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(950)
    await page.route(endpoint,paused)
    await markDeathSave(page,252)
    const a=await packet(first)
    assert.equal(a.baseVersion,4)
    await check({version:4,count:1,pending:true,token:a.mutationId})
    await sibling.setViewportSize(size)
    const siblingReady=sibling.waitForResponse(r=>r.url()===url+'api/char/concurrent/sessions'&&r.ok(),{timeout:15000})
    const replay=sibling.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:12000})
    await sibling.goto(target)
    const retried=await replay
    assert.ok(retried.ok())
    assert.equal(retried.request().postData(),packets[0])
    await check({version:5,count:0,pending:false,marks:1})
    await (await siblingReady).finished()
    await sibling.waitForTimeout(1200)
    await sibling.route(endpoint,later)
    await markDeathSave(sibling,300)
    const b=await packet(second)
    assert.equal(b.baseVersion,5)
    assert.notEqual(a.mutationId,b.mutationId)
    await check({version:5,count:1,pending:true,token:b.mutationId})
    const done=page.waitForResponse(r=>r.url()===endpoint,{timeout:6000})
    releaseFirst.resolve()
    await done
    await capture('queue-stale-receipt',650)
    await check({version:5,count:1,pending:true,token:b.mutationId})
    releaseSecond.resolve()
    await check({version:6,count:0,pending:false,marks:2})
    await sibling.close()
    await page.unroute(endpoint,paused)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1400)
    await check({version:6,count:0,pending:false,marks:2})
    assert.deepEqual(errors,[])
  } finally {
    releaseFirst.resolve()
    releaseSecond.resolve()
    await page.unroute(endpoint,paused)
    if(!sibling.isClosed()) await sibling.close()
  }
}

export const concurrentSheetState=async page=>page.evaluate(async()=>{
  const db=await new Promise((ok,fail)=>{
    const req=indexedDB.open('dndshare-compose')
    req.onsuccess=()=>ok(req.result)
    req.onerror=()=>fail(req.error)
  })
  try {
    const t=db.transaction('records','readonly')
    const get=key=>new Promise((ok,fail)=>{
      const req=t.objectStore('records').get('account:7:'+key)
      req.onsuccess=()=>ok(JSON.parse(req.result??'null'))
      req.onerror=()=>fail(req.error)
    })
    const [doc,ids]=await Promise.all([get('sheet:concurrent'),get('pending')])
    return {version:doc?.sheet?.version,pending:ids?.includes('concurrent')??false,
      count:doc?.draft?.edits?.length,token:doc?.draft?.sending?.mutationId,
      marks:doc?.sheet?.data?.values?.hp?.ds_success}
  } finally {db.close()}
})

export async function markDeathSave(editor,x) {
  await editor.mouse.click(171,51,{delay:55})
  await editor.waitForTimeout(950)
  await editor.mouse.click(x,315,{delay:55})
}
