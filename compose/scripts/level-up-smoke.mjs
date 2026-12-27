import assert from 'node:assert/strict'

export async function levelSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const endpoint=url+'api/char/hero/data'
  const current=async()=> (await (await page.request.get(url+'api/char/hero')).json()).data.values
  const original=await current()
  await page.goto(url+'#/char/hero')
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2400)
  await tap(359,32)
  await capture('level-menu')
  await tap(178,184)
  await capture('level-health',1600)
  if(process.argv.includes('--level-layout')){
    for(const [width,height] of [[834,1100],[1440,980]]){
      await page.setViewportSize({width,height})
      await capture('level-'+width,1200)
    }
    assert(!requests.some(r=>r.startsWith('PATCH ')))
    return
  }
  const plain=process.argv.includes('--only-level')
  if(plain){
    await tap(143,537)
    await capture('level-only')
  }else{
    await tap(147,742)
    await capture('level-before-roll')
    await tap(308,881)
    assert(!requests.some(r=>r.startsWith('PATCH ')))
    await tap(186,806)
    await capture('level-rolled')
    await tap(182,882)
    assert(!requests.some(r=>r.startsWith('PATCH ')))
    await tap(359,32)
    await tap(178,184)
    await page.waitForTimeout(1100)
    await tap(234,742)
    await capture('level-manual')
    await tap(100,772)
    await page.keyboard.press('Control+a')
    await page.keyboard.type('9')
    await capture('level-input')
  }
  assert(!requests.some(r=>r.startsWith('PATCH ')))
  const result=page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:8500})
  await tap(310,880)
  await capture(plain?'level-only-done':'level-done',1000)
  const response=await result
  assert.ok(response.ok())
  const patches=response.request().postDataJSON().patches
  const values=Object.fromEntries(patches.map(p=>[p.path.join('.'),p.value]))
  assert.equal(values['values.lvl'].level,5)
  if(plain){
    assert.equal(patches.length,1)
  }else{
    assert.equal(values['values.classes'][0].level,5)
    const hp=values['values.hp']
    assert.equal(hp.max.base,38)
    assert.equal(hp.current,30)
    assert.equal(hp.temp,2)
    assert.equal(hp.history.at(-1).gain,9)
    assert.deepEqual(hp.hitDice,[{die:'d8',total:5,used:0}])
  }
  assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,1)
  await tap(359,32)
  await tap(173,317)
  await capture('level-history')
  const history=async y=>{
    const saved=page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:8500})
    await tap(188,y)
    assert.ok((await saved).ok())
    await page.waitForTimeout(900)
  }
  await history(409)
  const restored=await current()
  for(const key of ['lvl','classes','hp','spells','abilities_class'])assert.deepEqual(restored[key],original[key])
  await tap(359,32)
  await tap(173,317)
  await history(450)
  const repeated=await current()
  assert.equal(repeated.lvl.level,5)
  assert.deepEqual(repeated.hp,plain?original.hp:values['values.hp'])
  assert.deepEqual(repeated.classes,plain?original.classes:values['values.classes'])
  assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,3)
}
