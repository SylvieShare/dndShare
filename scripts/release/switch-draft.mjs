import assert from 'node:assert/strict'
import {fixtureApi} from '../../compose/scripts/fixture-api.mjs'
import {profileRecords} from '../../compose/scripts/profile-boundary-smoke.mjs'
import {waitForShell} from './switch-engines.mjs'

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

// Expiry moves a pending write out of the account partition. Exercise it
// independently of the ordinary rollback where the login is still valid.
export async function expiredDraftRollback(browser,origin,prefix,switchTo){
  const owner=fixtureApi(true),guest=fixtureApi(false)
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915}})
  const page=await context.newPage()
  const errors=[]
  page.on('pageerror',error=>errors.push(error.message))
  const sealed='sealed-work:v1:7'
  const checkArchive=async()=>{
    const {profile,keys}=await profileRecords(page)
    assert.equal(profile,null)
    assert.ok(keys.includes(sealed),'Lost sealed work after expiry')
    assert.ok(!keys.some(key=>key.startsWith('account:7:')),'Expired account is still visible')
  }
  try{
    switchTo('standalone',owner)
    await page.goto(origin+'/handbook')
    await waitForShell(page,'active',prefix)
    const edit=await interruptSheetEdit(page,origin)
    switchTo('standalone',guest)
    await page.goto(origin+'/handbook')
    for(let i=0;i<100;i++){
      const {keys}=await profileRecords(page)
      if(keys.includes(sealed) && !keys.some(key=>key.startsWith('account:7:')))break
      await page.waitForTimeout(100)
    }
    await checkArchive()
    switchTo('vue',guest)
    await page.evaluate(async()=>{await (await navigator.serviceWorker.getRegistration()).update()})
    await waitForShell(page,'retired')
    await page.goto(origin+'/')
    await page.locator('.home-hero').first().waitFor({state:'visible'})
    await checkArchive()
    assert.ok(!guest.requests.some(row=>row.startsWith('PATCH ')))
    switchTo('split',owner)
    await edit.resume()
    const {profile,keys}=await profileRecords(page)
    assert.equal(profile.user.id,7)
    assert.ok(!keys.includes(sealed))
    assert.deepEqual(errors,[])
    console.log('Expired draft sealed through Vue rollback, original edit replayed by owner')
  }finally{await context.close()}
}
