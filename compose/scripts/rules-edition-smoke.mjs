import assert from 'node:assert/strict'

// Navigate within a single guest tab to catch leaked book and scroll state.
export async function rulesEditionSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.waitForTimeout(1400)
  const start=requests.length
  async function visit(input,name,canonical=input){
    await page.goto(url+'#/'+input)
    await page.waitForURL(url+'#/'+canonical,{timeout:6500})
    await capture('edition-'+name,1100)
  }
  async function end(name){
    await page.mouse.move(185,670)
    await page.mouse.wheel(0,20000)
    await capture('edition-'+name,1050)
  }
  const reading=()=>page.screenshot({clip:{x:12,y:82,width:365,height:510}})
  await visit('rules','default','rules/dnd5e/2014')
  await visit('rules/dnd5e/2024#origin','2024-origin')
  await visit('rules/cyberpunk/red','red')
  const red=await reading()
  await page.mouse.click(105,376)
  await page.waitForURL(url+'#/rules/cyberpunk/red#health',{timeout:5000})
  await capture('edition-red-health',1100)
  assert.ok(!red.equals(await reading()))
  await end('red-footer')
  const scopes=[]
  await page.route(url+'api/item-types**',route=>{
    const params=new URL(route.request().url()).searchParams
    scopes.push([params.get('sourceId'),params.get('sourceVersionId')])
    return route.fulfill({json:{types:[{id:505,sourceId:3,name:'Киберимпланты',countItems:1}]}})
  })
  await page.mouse.click(272,778)
  await page.waitForURL(url+'#/handbook?sourceVersionId=4',{timeout:5000})
  await capture('edition-red-handbook',1300)
  assert.deepEqual(scopes,[['3','4']])
  await page.unroute(url+'api/item-types**')
  await visit('rules/new-game/2014#cyberpunk','unknown')
  const unavailable=await reading()
  await visit('rules/new-game/2014#2024','unknown-other-anchor')
  assert.ok(unavailable.equals(await reading()))
  await visit('rules/vampire-tm/v20','v20')
  await visit('rules/dnd5e/2014/spellcasting#concentration','classic')
  await end('classic-license')
  await visit('rules','return','rules/dnd5e/2014')
  await visit('rules/dnd5e/2024','2024-top')
  await end('2024-footer')
  await visit('rules/cyberpunk/red#progress','red-end')
  await end('red-create-link')
  await page.mouse.click(91,778)
  await page.waitForURL(url+'#/chars/new/cyberpunk-red',{timeout:5000})
  await capture('edition-red-create',1500)
  assert.deepEqual(requests.slice(start).filter(row=>!row.startsWith('GET ')),[])
}

export async function practiceSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.waitForTimeout(1400)
  const first=requests.length
  async function visit(path,name){
    await page.goto(url+'#/rules/dnd5e/2014/'+path)
    await capture('practice-'+name,1300)
  }
  async function tap(x,y){
    await page.mouse.click(x,y,{delay:35})
    await page.waitForTimeout(410)
  }
  async function roll(x,y,name){
    const lower=()=>page.screenshot({clip:{x:266,y:821,width:100,height:64}})
    const idle=await lower()
    await tap(x,y)
    await capture('practice-'+name,940)
    assert.ok(!idle.equals(await lower()),'Missing roll notification: '+name)
    await tap(354,815)
  }
  await visit('checks#formula','check')
  await roll(93,389,'normal')
  await tap(242,235)
  await capture('practice-advantage')
  await roll(95,449,'advantage-roll')
  await tap(64,236)
  await roll(95,449,'disadvantage-roll')
  await visit('attacks#attack-flow','bow')
  await roll(228,405,'damage')
  await roll(92,405,'attack')
  await visit('health#hp-flow','health')
  await tap(161,293)
  await capture('practice-zero')
  await tap(249,293)
  await capture('practice-stable')
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),[])
}
