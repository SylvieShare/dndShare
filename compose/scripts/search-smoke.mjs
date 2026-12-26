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
