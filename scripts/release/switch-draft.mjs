import assert from 'node:assert/strict'

// Use the same synthetic character and saving throw as the two-tab queue test.
// Deliberately lose the acknowledgement only after the fixture server committed the edit.
export async function interruptSheetEdit(page,origin) {
  assert.equal(new URL(origin).hostname,'127.0.0.1')
  const actor=origin+'/api/char/concurrent'
  const endpoint=actor+'/data'
  const target=origin+'/char/concurrent'
  const state=()=>page.evaluate(async()=>{
    const db=await new Promise((ok,fail)=>{
      const req=indexedDB.open('dndshare-compose')
      req.onsuccess=()=>ok(req.result)
      req.onerror=()=>fail(req.error)
    })
    try {
      const store=db.transaction('records','readonly').objectStore('records')
      const get=key=>new Promise((ok,fail)=>{
        const req=store.get('account:7:'+key)
        req.onsuccess=()=>ok(JSON.parse(req.result??'null'))
        req.onerror=()=>fail(req.error)
      })
      const [sheet,ids]=await Promise.all([get('sheet:concurrent'),get('pending')])
      return {id:sheet?.draft?.sending?.mutationId,version:sheet?.sheet?.version,
        count:sheet?.draft?.edits?.length,pending:ids?.includes('concurrent')??false}
    } finally {db.close()}
  })
  const server=async()=>{
    const current=await (await page.request.get(actor)).json()
    assert.equal(current.version,5)
    assert.equal(current.data.values.hp.ds_success,1)
  }
  await page.setViewportSize({width:390,height:915})
  const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok())
  await page.goto(target)
  await ready
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1200)
  let packet
  const lose=async route=>{
    if(!packet){
      packet=route.request().postData()
      const response=await route.fetch()
      assert.equal(response.status(),200)
    }
    await route.abort('failed')
  }
  await page.route(endpoint,lose)
  await page.mouse.click(171,51,{delay:55})
  await page.waitForTimeout(950)
  const lost=page.waitForEvent('requestfailed',{predicate:r=>r.url()===endpoint && r.method()==='PATCH'})
  await page.mouse.click(252,315,{delay:55})
  await lost
  const {mutationId,baseVersion}=JSON.parse(packet)
  assert.ok(mutationId)
  assert.equal(baseVersion,4)
  const pending=async()=>assert.deepEqual(await state(),{id:mutationId,version:4,count:1,pending:true})
  await pending()
  await server()
  return {pending,async resume(){
    await page.unroute(endpoint,lose)
    const replay=page.waitForResponse(r=>r.url()===endpoint&&r.request().method()==='PATCH')
    await page.goto(target)
    const response=await replay
    assert.ok(response.ok())
    assert.equal(response.request().postData(),packet)
    await response.finished()
    for(let i=0;i<60 && (await state()).pending;i++)await page.waitForTimeout(100)
    const result=await state()
    assert.equal(result.pending,false)
    assert.equal(result.count,0)
    assert.equal(result.version,5)
    assert.ok(!result.id)
    await server()
  }}
}
