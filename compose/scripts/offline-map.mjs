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
  const until = async (predicate,timeout=10000) => {
    const started=Date.now()
    while (Date.now()-started<timeout) {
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
  if(page.url()!=='about:blank')await page.goto('about:blank')
  await page.goto(url + '#/maps/editor?id=library')
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1800)
  const patches = () => requests.filter(r => r === 'PATCH /maps/library').length
  const before = patches()
  const sent=[]
  page.on('request',r=>{
    if(r.method()==='PATCH'&&r.url()===url+'api/maps/library')sent.push(r.postDataJSON().mutationId)
  })
  let mutation,reconnectAt
  await page.mouse.click(144,31)
  await page.waitForTimeout(540)
  await page.mouse.click(135,445)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('Hall 55', {delay:45})
  await page.mouse.click(304,517)
  await until(saved => saved.title === 'Hall 55')
  assert.equal(patches(), before)
  // A development bundle has no shell worker. Let its static files load but
  // disconnect the loopback API from the very first authentication attempt.
  const worker=await page.evaluate(()=>!!navigator.serviceWorker?.controller)
  const api=url+'api/**'
  const disconnected=route=>route.abort('internetdisconnected')
  try {
    if(worker)await page.context().setOffline(true)
    else await page.route(api,disconnected)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1800)
    if(!worker)await page.context().setOffline(true)
    await page.mouse.click(276,82)
    const queued = await until(saved => saved.sending?.mutationId)
    assert.equal(queued.title, 'Hall 55')
    mutation=queued.sending.mutationId
    assert.deepEqual(sent,[],'offline save only queues the packet')
  } finally {
    if(!worker)await page.unroute(api,disconnected)
    reconnectAt=Date.now()
    await page.context().setOffline(false)
  }
  // Stay on the editor. Its recovered packet must resume without reloading or navigating.
  await until(saved => !saved.sending && saved.draft.remote.name === 'Hall 55',75000)
  assert.equal(patches(), before + 1)
  assert.deepEqual(sent,[mutation])
  return Date.now()-reconnectAt
}
