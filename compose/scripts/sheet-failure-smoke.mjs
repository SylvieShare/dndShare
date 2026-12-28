import assert from 'node:assert/strict'
import {concurrentSheetState,markDeathSave} from './queue-smoke.mjs'
import {join} from 'node:path'

export async function sheetFailureSmoke(root,url,requests,output) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const browser=root.context().browser()
  const start=requests.length
  for(const [id,tab,width,height] of [['hero','weapons',390,915],['runner','cyberware',390,915],['night','abilities',390,915],['hero','weapons',834,1100],['hero','weapons',1440,980]]){
    const page=await browser.newPage({locale:'ru-RU',viewport:{width,height},serviceWorkers:'block'})
    const errors=[]
    page.on('pageerror',e=>errors.push(e.message))
    const path=url+'#/char/'+id+'?tab='+tab
    let broken=true
    let downloads=0
    const capture=async name=>{
      await page.waitForTimeout(1250)
      await page.screenshot({path:join(output,'engine-'+id+'-'+width+'-'+name+'.png')})
    }
    try {
      await page.context().route(url+'sheet.wasm',route=>{
        downloads++
        if(broken)return route.fulfill({contentType:'application/wasm',body:'incomplete'})
        return route.continue()
      })
      const failed=page.waitForResponse(url+'sheet.wasm',{timeout:15000})
      await page.goto(path)
      await failed
      await capture('failed')
      assert.equal(page.url(),path)
      const calls=()=>requests.filter(r=>r==='GET /char/'+id).length
      const first=calls()
      assert.ok(first>0 && downloads>0)
      const before=await page.screenshot()
      const y=id==='runner'?334:161
      const x=width===390?278:width/2+134
      broken=false
      const retry=page.waitForResponse(r=>r.url()===url+'sheet.wasm' && r.ok(),{timeout:8000})
      await page.mouse.click(x,y)
      await retry
      await capture('ready')
      assert.equal(calls(),first,'Calculation retry reloaded the document')
      assert.equal(page.url(),path)
      assert.ok(!before.equals(await page.screenshot()))
      if(width===390) {
        await page.mouse.click(id==='runner'?111:id==='night'?87:154,id==='hero'?180:98)
        await page.waitForURL(url+'#/char/'+id+'?tab='+(id==='runner'?'skills':id==='hero'?'spells':'stats'),{timeout:5000})
      }
      console.log('Sheet retry passed',id,width)
    }finally{await page.close()}
    assert.deepEqual(errors,[])
  }
  assert.deepEqual(requests.slice(start).filter(r=>r.startsWith('PATCH /char/')||r.startsWith('DELETE ')),[])
  await exitToSession(browser,url)
  await pendingEdit(root,url,async name=>{
    await root.waitForTimeout(1400)
    await root.screenshot({path:join(output,'engine-'+name+'.png')})
  })
  console.log('Calculation retry preserved one pending edit and its receipt')
}

async function exitToSession(browser,url) {
  const page=await browser.newPage({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers:'block'})
  try {
    await page.context().route(url+'sheet.wasm',route=>route.fulfill({contentType:'application/wasm',body:'incomplete'}))
    const failed=page.waitForResponse(url+'sheet.wasm',{timeout:15000})
    await page.goto(url+'#/char/hero?tab=weapons&session=table')
    await failed
    await page.waitForTimeout(1250)
    const length=await page.evaluate(()=>window.history.length)
    await page.mouse.click(154,161)
    await page.waitForURL(url+'#/sessions/table',{timeout:6000})
    assert.equal(await page.evaluate(()=>window.history.length),length)
  } finally {await page.close()}
}

// The server has applied the edit but its acknowledgement has not reached the local outbox yet.
async function pendingEdit(page,url,capture){
  const endpoint=url+'api/char/concurrent/data'
  await page.setViewportSize({width:390,height:915})
  const loaded=page.waitForResponse(url+'api/char/concurrent/sessions',{timeout:15000})
  await page.goto(url+'#/char/concurrent')
  await loaded
  await page.waitForTimeout(1150)
  const release=Promise.withResolvers()
  let committed
  let writes=0
  await page.route(endpoint,async route=>{
    writes++
    committed=await route.fetch()
    await release.promise
    await route.fulfill({response:committed})
  })
  try {
    await page.evaluate(()=>{
      const engine=window.dndSheet
      window.dndSheet=input=>window.resumeCalculation ? engine(input) : Promise.resolve('{"error":"unavailable"}')
    })
    await markDeathSave(page,252)
    await capture('pending')
    const notice=await page.screenshot()
    assert.ok(committed?.ok())
    const before=await concurrentSheetState(page)
    assert.equal(before.count,1)
    assert.ok(before.pending && before.token)
    await page.evaluate(()=>{window.resumeCalculation=true})
    await page.mouse.click(265,161)
    await capture('pending-retry')
    assert.ok(!notice.equals(await page.screenshot()),'Retry did not restore the sheet')
    await page.mouse.click(90,180)
    await page.waitForURL(url+'#/char/concurrent?tab=weapons',{timeout:6000})
    assert.deepEqual(await concurrentSheetState(page),before)
    const receipt=page.waitForResponse(endpoint,{timeout:8000})
    release.resolve()
    await receipt
    await page.waitForTimeout(950)
    const after=await concurrentSheetState(page)
    assert.equal(after.count,0)
    assert.equal(after.pending,false)
    assert.equal(after.marks,1)
    assert.equal(writes,1)
  } finally {release.resolve()}
}
