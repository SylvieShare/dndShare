import assert from 'node:assert/strict'

export async function priorSessionSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  const key='account:7:world-position:table'
  const view='dnd-share:session-primary-view:v1:table'
  const session='#/sessions/table'
  const combat=process.argv.includes('--prior-combat')
  await page.evaluate(({view,session,combat})=>new Promise((resolve,reject)=>{
    localStorage.setItem(view,combat?'story':'npcs')
    localStorage.setItem('chapter-graph:last-arc:table',combat?'9':'5')
    localStorage.setItem('session-workspace:v1:table',JSON.stringify(combat?
      {mode:'combat',chapterId:1,sceneId:null,level:'chapters'}:{mode:'scenes',chapterId:1,sceneId:11,level:'blocks'}))
    localStorage.setItem('nested-graph:view:blocks:table:11',JSON.stringify({x:62,y:49,zoom:1.125}))
    localStorage.setItem('dnd-share:session-location-tree:v1:table','[41,42,-3]')
    localStorage.setItem('dnd-share:session-entity-history:v1:table',
      JSON.stringify([{type:'location',id:41,title:'do-not-copy'}]))
    history.replaceState(null,'',session)
    const open=indexedDB.open('dndshare-local',1)
    open.onupgradeneeded=()=>open.result.createObjectStore('records')
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const tx=db.transaction('records','readwrite')
      tx.objectStore('records').put({payload:{auth:true,user:{id:7}},expiresAt:Date.now()+60000},'identity')
      tx.oncomplete=()=>{db.close();resolve()}
      tx.onabort=()=>reject(tx.error)
    }
  }),{view,session,combat})
  async function position(storageKey=key) {
    return page.evaluate(key=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-compose',1)
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records')
        const get=tx.objectStore('records').get(key)
        tx.oncomplete=()=>{db.close();resolve(JSON.parse(get.result??'null'))}
        tx.onabort=()=>reject(tx.error)
      }
    }),storageKey)
  }
  async function enter(route,name,ready=()=>true) {
    await page.evaluate(route=>history.replaceState(null,'',route),route)
    const start=requests.length
    await page.reload()
    await page.waitForSelector('canvas')
    const until=Date.now()+15000
    while(Date.now()<until){
      const calls=requests.slice(start)
      if(calls.includes('GET /sessions/table') && await ready(calls)){
        await capture(name,750)
        return position()
      }
      await page.waitForTimeout(100)
    }
    throw Error(name+' did not finish restoring: '+JSON.stringify(requests.slice(start)))
  }
  if(process.argv.includes('--prior-deleted')){
    const target=url+'api/sessions/table/scenes/11/block-graph'
    let reads=0
    await page.route(url+'api/sessions/table/chapters/1/scene-graph',async route=>{
      if(!reads)return route.continue()
      const response=await route.fetch()
      const graph=await response.json()
      await route.fulfill({response,json:{...graph,scenes:graph.scenes.filter(s=>s.id!==11)}})
    })
    await page.route(target,async route=>{
      reads++
      return route.fulfill({status:404,json:{desc:'Сцена удалена'}})
    })
    const storyKey='account:7:story-position:table'
    const parentReady=async calls=>reads>0 && calls.includes('GET /sessions/table/chapters/1/scene-graph') &&
      (await position(storyKey))?.scene===null
    await enter(session+'?view=story','prior-missing-scene',parentReady)
    const chapter={arc:5,chapter:1,scene:null}
    assert.deepEqual(await position(storyKey),chapter)
    const start=requests.length
    await enter(session,'prior-missing-reopen',parentReady)
    assert.deepEqual(await position(storyKey),chapter)
    assert.equal(reads,1)
    assert.ok(requests.slice(start).includes('GET /sessions/table/chapters/1/scene-graph'))
    assert.ok(!requests.some(r=>r.startsWith('PATCH /sessions/table')))
    return
  }
  if(combat){
    const fromVue=await enter(session,'prior-combat',async()=>(await position())?.primary==='combat')
    assert.equal(fromVue.primary,'combat')
    const start=requests.length
    const rootReady=calls=>calls.includes('GET /sessions/table/chapter-graph')
    await enter(session+'?view=story','prior-combat-return',rootReady)
    const key='account:7:story-position:table'
    const chapters={arc:5,chapter:null,scene:null}
    assert.deepEqual(await position(key),chapters)
    await enter(session,'prior-combat-reopen',rootReady)
    assert.deepEqual(await position(key),chapters)
    assert.ok(requests.slice(start).includes('GET /sessions/table/chapter-graph'))
    assert.ok(!requests.slice(start).some(r=>r.endsWith('/scene-graph')||r.endsWith('/block-graph')))
    assert.ok(!requests.some(r=>r.startsWith('PATCH /sessions/table')))
    return
  }
  const saved=await enter(session,'prior-session-world',async()=>(await position())?.focus?.kind==='Npc')
  assert.equal(saved?.section,'Npc',JSON.stringify(saved))
  assert.equal(saved.focus?.kind,'Npc')
  assert.deepEqual(saved.trail,[{kind:'Location',id:41}])
  assert.deepEqual(saved.expanded,[41,42])
  assert.ok(!JSON.stringify(saved).includes('do-not-copy'))
  const next=await enter(session+'?view=events','prior-session-link',async()=>(await position())?.primary==='events')
  assert.equal(next.primary,'events')
  const reopened=await enter(session,'prior-session-reopen')
  assert.equal(reopened.primary,'events')
  assert.equal(await page.evaluate(view=>localStorage.getItem(view),view),'npcs')
  const board='account:7:story-board:table:blocks:11:camera'
  const blocksReady=async calls=>calls.includes('GET /sessions/table/scenes/11/block-graph') && !!await position(board)
  await enter(session+'?view=story','prior-story-blocks',blocksReady)
  const savedPosition='account:7:story-position:table'
  assert.deepEqual(await position(savedPosition),{arc:5,chapter:1,scene:11})
  const camera=await position(board)
  assert.equal(camera?.scale,1.125,JSON.stringify(camera))
  assert.ok(Number.isFinite(camera.center.x)&&Number.isFinite(camera.center.y))
  await page.evaluate(()=>{
    localStorage.removeItem('session-workspace:v1:table')
    localStorage.setItem('nested-graph:view:blocks:table:11','{"x":0,"y":0,"zoom":2}')
  })
  const before=requests.length
  await page.setViewportSize({width:390,height:915})
  await enter(session,'prior-story-phone',blocksReady)
  assert.deepEqual(await position(board),camera)
  if(process.argv.includes('--prior-fit')){
    const updated=async predicate=>{
      const until=Date.now()+6500
      let value
      do {
        value=await position(board)
        if(value && predicate(value))return value
        await page.waitForTimeout(100)
      }while(Date.now()<until)
      assert.fail('Unexpected graph camera '+JSON.stringify(value))
    }
    await page.mouse.click(185,882)
    await capture('story-fit-phone',800)
    const phone=await updated(c=>c.fitted && c.scale<camera.scale)
    assert.ok(phone.scale<camera.scale,JSON.stringify(phone))
    await page.setViewportSize({width:1440,height:980})
    await capture('story-fit-wide',900)
    const wide=await updated(c=>c.fitted && c.scale>phone.scale)
    assert.ok(Math.abs(wide.scale-1)<.01,JSON.stringify(wide))
    assert.ok(Math.abs(wide.center.x-320)<1 && Math.abs(wide.center.y-243)<1,JSON.stringify(wide))
    await page.setViewportSize({width:390,height:915})
    await enter(session,'story-fit-reopened',blocksReady)
    assert.deepEqual(await updated(c=>c.fitted && c.scale===phone.scale),phone)
    await page.keyboard.press('Equal')
    const manual=await updated(c=>!c.fitted && c.scale>phone.scale)
    assert.ok(Math.abs(manual.scale/phone.scale-1.15)<.001)
    await page.setViewportSize({width:1440,height:980})
    await page.waitForTimeout(850)
    assert.deepEqual(await position(board),manual,'Manual zoom must exit auto-fit')
    console.log('Verified story fit and manual zoom',phone.scale,wide.scale,manual.scale)
  }
  assert.ok(requests.slice(before).includes('GET /sessions/table/scenes/11/block-graph'))
  assert.ok(!requests.some(r=>r.startsWith('PATCH /sessions/table')))
}
