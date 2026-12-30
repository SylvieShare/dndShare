import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'

const image = fileURLToPath(new URL('../shared/content/illustrations/brand_mark.webp', import.meta.url))

export async function iconCacheSmoke(page, url, capture) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  await page.setViewportSize({width: 390, height: 915})
  let revision = 1
  const hits = []
  const icon = () => '/api/storage/images/' + (9400 + revision)
  await page.route(url + 'api/storage/images/940*', route => {
    hits.push(new URL(route.request().url()).pathname)
    return route.fulfill({path: image, contentType: 'image/webp', headers: {'cache-control': 'no-store'}})
  })
  for (const endpoint of ['chars', 'char/hero']) {
    await page.route(url + 'api/' + endpoint, async route => {
      const json = await (await route.fetch()).json()
      const hero = endpoint === 'chars' ? json.chars.find(row => row.uuid === 'hero') : json
      hero.iconImageUrl = icon()
      await route.fulfill({json})
    })
  }
  async function visit(path) {
    await page.goto(url + '#/' + path)
    await page.waitForSelector('canvas',{timeout:20000})
    await page.waitForTimeout(1400)
  }
  const statIcons = Array.from({length: 6}, (_, i) => '/api/storage/images/' + (9501 + i))
  const artworkHits = []
  let releaseArtwork
  const heldArtwork = new Promise(resolve => { releaseArtwork = resolve })
  await page.route(url + 'api/storage/images/950*', async route => {
    artworkHits.push(new URL(route.request().url()).pathname)
    await heldArtwork
    return route.fulfill({path: image, contentType: 'image/webp', headers: {'cache-control': 'no-store'}})
  })
  // The offline catalogue may finish before the sheet asks for suggestions.
  // Provide the same dictionary in both responses before starting the app.
  const stats=statIcons.map((iconImageUrl, i) => ({
    id: i + 1, typeId: 16, value: ['Сила', 'Ловкость', 'Выносливость', 'Интеллект', 'Мудрость', 'Харизма'][i], iconImageUrl,
  }))
  for (const endpoint of ['suggest/batch','handbook/sync']){
    await page.route(url+'api/'+endpoint+'?*',async route=>{
      const response=await route.fetch()
      const json=await response.json()
      if(endpoint==='suggest/batch')json.items['16']=stats
      else if(new URL(route.request().url()).searchParams.get('sourceId')==='1')json.metadata.suggests['16']=stats
      await route.fulfill({response,json})
    })
  }
  const starting = page.waitForRequest(request => statIcons.includes(new URL(request.url()).pathname))
  try {
    await visit('chars')
    await capture('shared-icon-list')
    assert.deepEqual(hits, [icon()])
    const sheet=page.waitForResponse(r=>r.url()===url+'api/char/hero' && r.ok(),{timeout:10000})
    await page.goto(url + '#/char/hero')
    await Promise.all([starting,sheet])
    await capture('sheet-stat-art-loading', 450)
    assert.equal(new Set(artworkHits).size,artworkHits.length,'duplicate request while the dictionary was still loading')
  } finally { releaseArtwork() }
  await page.waitForTimeout(1200)
  assert.deepEqual([...artworkHits].sort(), statIcons, 'The six stat icons were not requested together')
  await capture('shared-icon-sheet')
  await page.mouse.click(108, 175)
  await page.waitForTimeout(560)
  await page.mouse.click(24, 174)
  await page.waitForTimeout(560)
  await visit('chars')
  assert.deepEqual(hits, [icon()], 'Opening a sheet or revisiting the list downloaded the portrait again')
  const original = icon()
  revision++
  await visit('char/hero')
  assert.deepEqual(hits, [original, icon()], 'A replacement portrait must use its new URL')
  assert.deepEqual([...artworkHits].sort(), statIcons, 'Reopening the sheet fetched the stat icons again')
  const ready=page.waitForResponse(r=>r.url()===url+'api/char/hero' && r.ok(),{timeout:15000})
  await page.reload()
  await ready
  await page.waitForTimeout(1400)
  await capture('shared-icon-reloaded')
  assert.deepEqual([...artworkHits].sort(),statIcons,'the persisted dictionary should survive a fresh runtime')
  console.log('Verified shared character image, replacement and six dictionary downloads',hits,artworkHits)
}
