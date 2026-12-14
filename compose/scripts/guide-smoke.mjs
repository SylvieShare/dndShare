import assert from 'node:assert/strict'

// Reset only the synthetic profiles belonging to this local server.
export async function guideSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const phone={width:390,height:915}
  await page.setViewportSize(phone)
  const sheet={flowId:'character',sourceKey:'edition:1',device:'mobile'}
  const table={flowId:'session-dm',sourceKey:'source:1',device:'mobile'}
  const reset=async key=>page.evaluate(async entry=>{
    const response=await fetch('/api/account/tutorials/reset',{method:'POST',body:JSON.stringify(entry)})
    if(!response.ok)throw Error('Failed to reset local tutorial')
  },key)
  const load=async path=>{
    await page.goto(url+'#/'+path)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1700)
  }
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(400)
  }
  async function finish(x,y,key,status) {
    const saved=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url()===url+'api/account/tutorials',{timeout:8500})
    await tap(x,y)
    const result=await saved
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    assert.ok(body.revision>0)
    assert.deepEqual(body,{...key,status,revision:body.revision})
    await page.waitForTimeout(300)
  }
  await reset(sheet)
  await reset(table)
  const first=requests.length
  await load('char/hero')
  await capture('guide-sheet')
  await tap(158,45)
  for(let i=1;i<=9;i++) {
    await tap(319,862)
    if(i===3)await capture('guide-health')
    if(i===6)await capture('guide-inventory')
  }
  await finish(314,860,sheet,'completed')
  await capture('guide-return')
  await load('sessions/table')
  await tap(319,862)
  await tap(319,862)
  await capture('guide-session')
  await finish(307,711,table,'dismissed')
  await capture('guide-session-return')
  const edits=requests.slice(first).filter(row=>!row.startsWith('GET '))
  assert.deepEqual(edits,['PUT /account/tutorials','PUT /account/tutorials'])
  await load('sessions/table')
  await capture('guide-seen')
  assert.equal(requests.filter(r=>r==='PUT /account/tutorials').length,2)
}
