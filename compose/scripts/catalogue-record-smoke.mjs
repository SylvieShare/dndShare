import {creationResponse,createdResource} from './creation-requests.mjs'
import assert from 'node:assert/strict'

// Use the signed-in, local-only test user. No mutations are made to catalogue content outside this fixture.
export async function catalogueRecordSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/8')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(420)
  }
  async function mutate(method,path,x,y) {
    const done=page.waitForResponse(r=>path==='items'?creationResponse(r,url):r.request().method()===method && r.url().split('?')[0]===url+'api/'+path,{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    return result.request().postDataJSON()
  }
  await tap(346,94)
  if(process.argv.includes('--interrupt-draft')){
    // First composition of the rich text editor can finish after the panel opens.
    await page.waitForTimeout(1600)
  }else await page.waitForTimeout(600)
  await tap(114,580)
  await page.keyboard.type('Test hero',{delay:30})
  await tap(105,775)
  const interrupted=process.argv.includes('--interrupt-draft')
  if(interrupted)await page.evaluate(()=>{
    const put=IDBObjectStore.prototype.put
    window.draftAttempts=0
    IDBObjectStore.prototype.put=function(value,key){
      const result=put.apply(this,arguments)
      if(typeof key==='string' && key.includes(':form:item:') && value.includes('Record')){
        window.draftAttempts++
        if(window.draftAttempts===1)this.transaction.abort()
      }
      return result
    }
  })
  await page.keyboard.type('Record',{delay:40})
  if(interrupted){
    try {await page.waitForFunction(()=>window.draftAttempts>=2,undefined,{timeout:8500})}
    catch(error){
      console.log('Draft attempts',await page.evaluate(()=>window.draftAttempts))
      await capture('draft-interruption-failed')
      throw error
    }
    assert.equal(await page.evaluate(()=>window.draftAttempts),2,'Interrupted final keystroke must be retried once')
  }
  await capture('catalogue-new')
  const restore=process.argv.includes('--restore-form')
  const draft=()=>page.evaluate(()=>new Promise((resolve,reject)=>{
    const open=indexedDB.open('dndshare-compose')
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const request=db.transaction('records').objectStore('records').openCursor()
      request.onsuccess=()=>{
        const row=request.result
        if (!row || row.key.includes(':form:item:')) {
          db.close()
          resolve(row?.value??null)
        } else row.continue()
      }
    }
  }))
  if (restore) {
    await page.waitForTimeout(500)
    const stored=await draft()
    assert.match(stored,/Record/)
    assert.equal(JSON.parse(stored).fields.name,'Test hero')
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1750)
    await tap(346,94)
    await capture('catalogue-restored',700)
    assert.equal(requests.filter(r=>createdResource(r)==='items').length,0)
    if(interrupted)console.log('Recovered interrupted local edit before submission')
  }
  const item=await mutate('PUT','items',316,877)
  assert.equal(item.name,'Test hero')
  assert.equal(item.typeId,8)
  assert.match(item.data.desc,/^(?:Record|<p>Record<\/p>)$/)
  assert.equal(item.compatibility[0].sourceVersionId,1)
  await page.waitForURL(url+'#/handbook/objects/8?item=117&sourceVersionId=1',{timeout:5500})
  await page.waitForTimeout(950)
  if (restore) {
    assert.equal(await draft(),null)
    assert.equal(requests.filter(r=>createdResource(r)==='items').length,1)
  }
  await tap(326,890)
  await capture('catalogue-edit')
  await tap(155,465)
  await page.keyboard.type('Hero',{delay:40})
  if (process.argv.includes('--restore-conflict')) {
    await page.waitForTimeout(500)
    const saved=await draft()
    assert.equal(JSON.parse(saved).fields.english,'Hero')
    const endpoint=url+'api/items/117'
    const other=await page.request.put(endpoint,{data:{...item,nameEn:'Server name',changedAt:'2026-12-01T00:00:01Z'}})
    assert.ok(other.ok())
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    const detail=()=>page.screenshot({clip:{x:10,y:610,width:360,height:195}})
    const closed=await detail()
    const checked=page.waitForResponse(r=>r.url()===url+'api/items/by-ids?ids=117' && r.ok(),{timeout:8000})
    await tap(326,890)
    assert.equal((await (await checked).json()).items[0].nameEn,'Server name')
    await capture('draft-conflict',1200)
    assert.ok(!closed.equals(await detail()),'No comparison visible')
    await page.keyboard.press('Escape')
    await page.waitForTimeout(700)
    assert.ok(closed.equals(await detail()),'One Escape must close the comparison')
    assert.equal(await draft(),saved)
    assert.equal(requests.filter(r=>r==='PUT /items/117').length,1)
    const latest=await (await page.request.get(url+'api/items/by-ids?ids=117')).json()
    assert.equal(latest.items[0].nameEn,'Server name')
    return
  }
  if (process.argv.includes('--edit-conflict')) {
    const endpoint=url+'api/items/117'
    let intercepted=0
    await page.route(endpoint+'?*',async route=>{
      const req=route.request()
      assert.equal(req.method(),'PUT')
      assert.equal(new URL(req.url()).searchParams.get('expectedVersion'),'2026-12-01T00:00:00.123456Z')
      assert.equal(req.postDataJSON().nameEn,'Hero')
      const other=await page.request.put(endpoint,{data:{...req.postDataJSON(),nameEn:'Server name',changedAt:'2026-12-01T00:00:01Z'}})
      assert.ok(other.ok())
      intercepted++
      await route.fulfill({status:409,json:{desc:'Concurrent edit'}})
    },{times:1})
    await tap(315,880)
    await capture('edit-conflict',1400)
    assert.equal(intercepted,1)
    await tap(310,880)
    await capture('edit-preserved')
    const latest=await (await page.request.get(url+'api/items/by-ids?ids=117')).json()
    assert.equal(latest.items[0].nameEn,'Server name')
    await tap(315,880)
    await capture('edit-conflict-retry',1000)
    assert.equal(requests.filter(r=>r==='PUT /items/117').length,1)
    return
  }
  const update=await mutate('PUT','items/117',315,880)
  assert.equal(update.nameEn,'Hero')
  assert.equal(update.data.desc,item.data.desc)
  assert.ok(!('contentSourceIds' in update))
  return {tap,mutate}
}
