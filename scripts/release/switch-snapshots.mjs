import assert from 'node:assert/strict'
import path from 'node:path'

// Read the old client's actual localStorage snapshots. The only post-cutover
// character write allowed in this isolated scenario is a single private copy.
export async function recoverVueSnapshot(browser,origin,output,requests,selectClient) {
  assert.equal(new URL(origin).hostname,'localhost')
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:1280,height:800}})
  const errors=[]
  context.on('page',page=>page.on('pageerror',error=>errors.push(error.message)))
  await context.route(/^https:/,route=>route.abort())
  const actor=origin+'/api/char/hero'
  const key='dndshare.characterSnapshots.v1.hero'
  try {
    selectClient('split')
    const vue=await context.newPage()
    await vue.goto(origin+'/char/hero?tab=journal')
    await vue.getByText('Проверить карту библиотеки',{exact:true}).first().waitFor({timeout:15000})
    await vue.waitForTimeout(1000)
    const editor=vue.locator('.desc-editor')
    for(const text of ['First local note','Second local note','Final local note']){
      if(!await editor.count())await vue.mouse.click(653,216)
      const saved=vue.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===actor+'/data' &&
        r.request().postDataJSON().patches.some(p=>p.value===text),{timeout:10000})
      await editor.fill(text,{timeout:5000})
      await vue.mouse.click(815,172)
      assert.ok((await saved).ok())
      await vue.waitForFunction(({key,text})=>JSON.parse(localStorage.getItem(key)??'[]').at(-1)?.values.notes===text,
        {key,text},{timeout:6500})
    }
    await vue.close()
    const before=await (await context.request.get(actor)).json()
    assert.equal(before.data.values.notes,'Final local note')
    selectClient('primary')
    const page=await context.newPage()
    await page.setViewportSize({width:390,height:915})
    await page.route(actor+'/history**',r=>r.fulfill({json:{changes:[]}}))
    const history=page.waitForResponse(r=>r.url().startsWith(actor+'/history') && r.ok(),{timeout:12000})
    await page.goto(origin+'/char/hero?tab=history')
    await history
    await page.locator('#dnd-root canvas').first().waitFor({timeout:15000})
    await page.waitForTimeout(1600)
    const raw=await page.evaluate(key=>localStorage.getItem(key),key)
    const snapshots=JSON.parse(raw)
    assert.equal(snapshots.length,3)
    assert.equal(snapshots[1].values.notes,'Second local note')
    const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(650)}
    const capture=name=>page.screenshot({path:path.join(output,name+'.png')})
    const start=requests.length
    const verified=page.waitForResponse(r=>r.url()===actor && r.ok(),{timeout:8000})
    await tap(302,242)
    await verified
    await page.waitForTimeout(500)
    await capture('actual-snapshot-list')
    await tap(290,655)
    await capture('actual-snapshot-compare')
    await tap(305,880)
    await capture('actual-snapshot-confirm')
    assert.ok(requests.slice(start).every(r=>r.startsWith('GET ')))
    const created=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===actor+'/snapshot-copy',{timeout:8500})
    await tap(255,527)
    const result=await created
    assert.ok(result.ok())
    const restored=await (await context.request.get(origin+'/api/char/'+(await result.json()).uuid)).json()
    const expected=structuredClone(snapshots[1])
    expected.values.name+=' · снимок'
    assert.deepEqual(restored.data,expected)
    assert.equal(restored.publicVisible,false)
    assert.deepEqual(await (await context.request.get(actor)).json(),before)
    assert.equal(await page.evaluate(key=>localStorage.getItem(key),key),raw)
    assert.deepEqual(requests.slice(start).filter(r=>!r.startsWith('GET ')),['POST /char/hero/snapshot-copy'])
    await capture('actual-snapshot-copy')
    assert.deepEqual(errors,[])
    console.log('Restored the middle of three Vue snapshots into a separate character, original sheet unchanged')
  } finally {await context.close()}
}
