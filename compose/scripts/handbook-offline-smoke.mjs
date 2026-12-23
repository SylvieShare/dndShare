import assert from 'node:assert/strict'

export async function handbookOfflineSmoke(page, url, capture, requests) {
  const sources = [1, 2, 3]
  const ready = () => page.evaluate(async ids => {
    if (!(await indexedDB.databases()).some(db => db.name === 'dndshare-compose')) return false
    const db = await new Promise((resolve, reject) => {
      const opening = indexedDB.open('dndshare-compose', 1)
      opening.onsuccess = () => resolve(opening.result)
      opening.onerror = () => reject(opening.error)
    })
    try {
      if (!db.objectStoreNames.contains('records')) return false
      return await new Promise((resolve, reject) => {
        const records = db.transaction('records').objectStore('records')
        const snapshots = ids.map(id => records.get('account:7:library:' + id))
        records.transaction.oncomplete = () => resolve(snapshots.every(row => JSON.parse(row.result || 'null')?.checkedAt))
        records.transaction.onerror = () => reject(records.transaction.error)
      })
    } finally { db.close() }
  }, sources)
  for (let attempt = 0; attempt < 120 && !await ready(); attempt++) await page.waitForTimeout(250)
  assert.ok(await ready(), 'No complete offline snapshot for each system. Requests: ' + requests.join(', '))
  assert.equal(requests.filter(path => path === 'GET /handbook/sync').length, sources.length)
  assert.ok(!requests.includes('GET /suggest/1'))

  const missing = []
  await page.route('**/api/**', route => {
    missing.push(new URL(route.request().url()).pathname)
    return route.abort('internetdisconnected')
  })
  await page.goto(url + '#/handbook/dictionary/1')
  await capture('handbook-offline-dictionary', 1500)
  assert.ok(!missing.includes('/api/suggest/1'))
  console.log('Automatic handbook downloads for all systems and first offline dictionary opening passed')
}
