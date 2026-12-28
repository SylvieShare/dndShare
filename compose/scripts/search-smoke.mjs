import assert from 'node:assert/strict'

// Search uses exactly the local fixture and the bundled articles.
export async function searchSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url+'#/')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function visit(name,input,path) {
    await page.mouse.click(104,95,{delay:75})
    await page.waitForTimeout(670)
    await page.keyboard.insertText(input)
    await capture(name,1200)
    await page.keyboard.press('ArrowDown')
    await page.waitForTimeout(350)
    await page.keyboard.press('Enter')
    await page.waitForURL(url+'#/'+path,{timeout:5500})
    await page.waitForTimeout(950)
  }
  const first=requests.length
  await visit('search-item','Bard','handbook/item/51?sourceVersionId=1')
  await visit('search-suggest','common','handbook/dictionary/1/24')
  await visit('search-rule','концентрация','rules/dnd5e/2014/spellcasting#concentration')
  await capture('search-rule-section')
  // A signed-in client can already have both indexes from automatic sync.
  if (!requests.includes('GET /handbook/sync')) {
    assert.ok(requests.slice(first).includes('GET /suggest/search'))
    assert.ok(requests.slice(first).includes('GET /items/search-multi'))
  }
  assert.ok(requests.slice(first).every(call=>call.startsWith('GET ')))
}

// Send the dictionary first, then insert an item above the selected destination.
export async function searchControlsSmoke(page,url,capture){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function search(query){
    await page.mouse.click(104,95,{delay:75})
    await page.waitForTimeout(670)
    await page.keyboard.insertText(query)
    await page.waitForTimeout(900)
  }
  async function enter(path){
    await page.keyboard.press('Enter')
    await page.waitForURL(url+'#/'+path,{timeout:5500})
    await page.waitForTimeout(900)
  }
  await search('Bard')
  await capture('search-unselected')
  await enter('search?q=Bard&sourceVersionId=1')
  await search('NoMatchingRecords')
  await capture('search-empty')
  await enter('search?q=NoMatchingRecords&sourceVersionId=1')
  let pending
  await page.route(url+'api/items/search-multi**',route=>{
    const params=new URL(route.request().url()).searchParams
    if(params.get('q')!=='common')return route.continue()
    assert.equal(params.get('sourceVersionId'),'1')
    pending=route
  })
  await search('common')
  assert.ok(pending)
  await page.keyboard.press('ArrowDown')
  await page.waitForTimeout(300)
  await pending.fulfill({json:{items:[{id:51,typeId:5,name:'Common item'}]}})
  await capture('search-selection-stable')
  await enter('handbook/dictionary/1/24')
  await page.route(url+'api/suggest/search**',route=>route.fulfill({status:503,json:{error:'Unavailable'}}),{times:1})
  await search('концентрация')
  await capture('search-partial')
  await page.keyboard.press('ArrowUp')
  await page.keyboard.press('ArrowUp')
  await enter('rules/dnd5e/2014/spellcasting#concentration')
  await search('Bard')
  await page.keyboard.press('Escape')
  await capture('search-closed')
  assert.equal(page.url(),url+'#/rules/dnd5e/2014/spellcasting#concentration')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/rules/dnd5e/2014')
  await capture('search-index',1300)
  await page.mouse.click(125,433)
  await page.keyboard.insertText('КОНЦЕНТРАЦИЯ')
  await capture('search-index-section')
  await page.mouse.click(165,573)
  await page.waitForURL(url+'#/rules/dnd5e/2014/spellcasting#concentration',{timeout:5500})
  await capture('search-index-anchor')
}
