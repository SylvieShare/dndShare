import assert from 'node:assert/strict'

export async function storyGraphSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const read=async()=>await (await page.request.get(root+'/chapter-graph')).json()
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:55});await page.waitForTimeout(540)}
  const drag=async(x,y,tx,ty)=>{
    await page.mouse.move(x,y)
    await page.mouse.down()
    await page.mouse.move(tx,ty,{steps:18})
    await page.mouse.up()
    await page.waitForTimeout(900)
  }
  await page.setViewportSize({width:834,height:1100})
  const ready=page.waitForResponse(r=>r.url()===root+'/chapter-graph'&&r.ok(),{timeout:12000})
  await page.goto(url+'#/sessions/table')
  await ready
  await capture('story-layout',1800)
  assert.equal((await read()).chapters.length,3)
  await drag(362,265,222,544)
  await capture('story-created-link')
  const link=(await read()).edges.find(e=>e.toChapterId===3)
  assert.equal(link?.fromChapterId,1)
  await tap(452,266)
  await capture('story-link-menu')
  await tap(525,390)
  await capture('story-reversed')
  assert.equal((await read()).edges.find(e=>e.id===2).fromChapterId,2)
  await drag(402,266,250,525)
  await capture('story-rewired')
  assert.equal((await read()).edges.find(e=>e.id===2).toChapterId,3)
  const peer=await page.context().browser().newPage({locale:'ru-RU',viewport:{width:834,height:1100}})
  const peerReady=peer.waitForResponse(r=>r.url()===root+'/chapter-graph'&&r.ok(),{timeout:15000})
  await peer.goto(url+'#/sessions/table')
  await peerReady
  await peer.waitForTimeout(1400)
  const stored=(target,suffix)=>target.evaluate(async key=>{
    const result=req=>new Promise((resolve,reject)=>{
      req.onsuccess=()=>resolve(req.result)
      req.onerror=()=>reject(req.error)
    })
    const db=await result(indexedDB.open('dndshare-compose'))
    try{
      const data=await result(db.transaction('records','readonly').objectStore('records').get(key))
      return data?JSON.parse(data):null
    }finally{db.close()}
  },'account:7:story-board:table:chapters:5:'+suffix)
  const moves=()=>requests.filter(r=>r==='PATCH /sessions/table/graph-nodes/positions').length
  await page.keyboard.press('Control+a')
  await capture('story-selected')
  await drag(212,264,235,365)
  await capture('story-shift')
  const camera=await stored(page,'camera')
  assert.ok(camera?.scale>0)
  const rows=(await read()).chapters
  assert.equal(moves(),1)
  assert.ok(rows[0].positionY>75,JSON.stringify(rows))
  assert.ok(Math.abs(rows[0].positionY-rows[1].positionY)<.01)
  assert.ok(Math.abs(rows[2].positionY-rows[0].positionY-310)<.01)
  assert.ok(Math.abs(rows[1].positionX-rows[0].positionX-390)<.01)
  try {
    await peer.mouse.move(209,260)
    await peer.mouse.down()
    await peer.mouse.move(151,420,{steps:16})
    await peer.mouse.up()
    await peer.waitForTimeout(1400)
    assert.equal(moves(),1,'Stale peer overwrote the latest group movement')
    assert.deepEqual((await read()).chapters,rows)
    assert.equal((await stored(peer,'move'))?.changes[0].id,1)
  } finally { await peer.close() }
  await page.keyboard.press('Escape')
  await page.mouse.move(219,334)
  await page.mouse.down()
  await page.mouse.move(290,412,{steps:12})
  await page.keyboard.press('Escape')
  await page.mouse.up()
  await page.waitForTimeout(500)
  assert.equal(moves(),1,'Cancelled movement sent a request')
  const endpoint=root+'/graph-nodes/positions'
  let lost=false
  const stop=async route=>{
    const response=await route.fetch()
    assert.ok(response.ok())
    lost=true
    await route.abort()
  }
  const offline=route=>lost?route.abort():route.continue()
  await page.route(root+'/chapter-graph',offline)
  await page.route(endpoint,stop)
  await drag(223,344,292,465)
  await capture('story-interrupted',1000)
  assert.equal(moves(),2)
  const pending=await stored(page,'move')
  assert.equal(pending.changes.length,1)
  const committed=(await read()).chapters
  assert.ok(Math.abs(committed[0].positionY-pending.changes[0].to.y)<.01)
  await page.unroute(root+'/chapter-graph',offline)
  await page.unroute(endpoint,stop)
  const before=await stored(page,'camera')
  assert.deepEqual(before,camera,'An interruption banner changed the persisted camera')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('story-reopened',2000)
  assert.equal(await stored(page,'move'),null)
  assert.deepEqual(await stored(page,'camera'),before)
  assert.equal(moves(),2)
  assert.deepEqual((await read()).chapters,committed)
}
