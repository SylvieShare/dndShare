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
    await page.waitForTimeout(1400)
  }
  await visit('chars')
  await capture('shared-icon-list')
  assert.deepEqual(hits, [icon()])
  const statIcons = Array.from({length: 6}, (_, i) => '/api/storage/images/' + (9501 + i))
  const artworkHits = []
  let releaseArtwork
  const heldArtwork = new Promise(resolve => { releaseArtwork = resolve })
  await page.route(url + 'api/storage/images/950*', async route => {
    artworkHits.push(new URL(route.request().url()).pathname)
    await heldArtwork
    return route.fulfill({path: image, contentType: 'image/webp', headers: {'cache-control': 'no-store'}})
  })
  await page.route(url + 'api/suggest/batch?*', async route => {
    const json = await (await route.fetch()).json()
    json.items['16'] = statIcons.map((iconImageUrl, i) => ({
      id: i + 1, typeId: 16, value: ['Сила', 'Ловкость', 'Выносливость', 'Интеллект', 'Мудрость', 'Харизма'][i], iconImageUrl,
    }))
    await route.fulfill({json})
  })
  const starting = page.waitForRequest(request => statIcons.includes(new URL(request.url()).pathname))
  await page.goto(url + '#/char/hero')
  try {
    await starting
    await capture('sheet-stat-art-loading', 0)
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
  console.log('Verified shared character image and replacement', hits)
}
