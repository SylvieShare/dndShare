import assert from 'node:assert/strict'

// This fixture entry point is called only from the loopback smoke server, with synthetic user 7.
export async function offlineMap(page, url, requests) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  const read = () => page.evaluate(() => new Promise((resolve, reject) => {
    const open = indexedDB.open('dndshare-compose', 1)
    open.onerror = () => reject(open.error)
    open.onsuccess = () => {
      const db = open.result
      const get = db.transaction('records').objectStore('records').get('account:7:map:library')
      get.onsuccess = () => { db.close(); resolve(get.result ? JSON.parse(get.result) : null) }
      get.onerror = () => reject(get.error)
    }
  }))
  const until = async predicate => {
    for (let attempts = 0; attempts < 80; attempts++) {
      const saved = await read()
      if (saved && predicate(saved)) return saved
      await page.waitForTimeout(125)
    }
    const saved = await read()
    console.log('Map state', saved?.title, saved?.draft?.remote?.revision, Boolean(saved?.sending), page.url())
    await page.screenshot({path:'build/smoke/map-failure.png'})
    throw new Error('Expected local map state was not reached')
  }

  await page.setViewportSize({width:412, height:915})
  await page.goto(url + '#/maps/editor?id=library')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1800)
  const patches = () => requests.filter(r => r === 'PATCH /maps/library').length
  const before = patches()
  await page.mouse.click(144,31)
  await page.waitForTimeout(540)
  await page.mouse.click(135,445)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('Hall 55', {delay:45})
  await page.mouse.click(304,517)
  await until(saved => saved.title === 'Hall 55')
  assert.equal(patches(), before)
  try {
    await page.context().setOffline(true)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1800)
    await page.mouse.click(276,82)
    const queued = await until(saved => saved.sending?.mutationId)
    assert.equal(queued.title, 'Hall 55')
  } finally { await page.context().setOffline(false) }
  await page.goto(url + '#/chars')
  await page.reload()
  await page.waitForSelector('canvas')
  await until(saved => !saved.sending && saved.draft.remote.name === 'Hall 55')
  assert.equal(patches(), before + 1)
}
