import assert from 'node:assert/strict'

// Both links point to the same pager item. The visible mode must survive reload
// and switching modes must preserve the current character and history depth.
export async function combatRoutesSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const start=requests.length
  const root=url+'#/char/hero?tab='
  const open=async tab=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===url+'api/char/hero'+(tab==='journal'?'/journal':'') && r.ok(),{timeout:15000})
    await page.goto(root+tab)
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    assert.equal(page.url(),root+tab)
  }
  const tap=async(x,y)=>{
    await page.mouse.click(x,y)
    await page.waitForTimeout(800)
  }
  const pane=()=>page.screenshot({clip:{x:12,y:282,width:366,height:246}})
  async function samePane(expected,reason){
    const until=Date.now()+4500
    do{
      if((await pane()).equals(expected))return
      await page.waitForTimeout(120)
    }while(Date.now()<until)
    assert.fail(reason)
  }
  await open('basic-actions')
  const history=await page.evaluate(()=>window.history.length)
  await capture('combat-guide-initial')
  const rules=await pane()
  await tap(310,245)
  await capture('combat-from-reference')
  assert.equal(page.url(),root+'combat')
  const actions=await pane()
  assert.ok(!actions.equals(rules))
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2100)
  await samePane(actions,'Reload must reopen actions')
  await tap(310,245)
  assert.equal(page.url(),root+'basic-actions')
  await capture('combat-guide-restored')
  await samePane(rules,'Guide must reopen after switching')
  assert.equal(await page.evaluate(()=>window.history.length),history)
  assert.ok(!requests.slice(start).includes('POST /char/hero/journals'),'Opening combat created a journal')
  await open('journal')
  await tap(367,173)
  assert.equal(page.url(),root+'combat')
  await samePane(actions,'The adjacent precomposed tab must open actions')
  assert.equal(requests.slice(start).filter(r=>r==='POST /char/hero/journals').length,1)
  await open('journal')
  await capture('combat-journal-return')
  assert.equal(requests.slice(start).filter(r=>r==='POST /char/hero/journals').length,1)
  assert.ok(!requests.slice(start).some(r=>r==='PATCH /char/hero/data'))
}
