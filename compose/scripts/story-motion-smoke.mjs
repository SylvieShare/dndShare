import assert from 'node:assert/strict'

export async function storyMotionSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const scenes=root+'/chapters/1/scene-graph'
  await page.setViewportSize({width:834,height:1100})
  await page.route(root+'/chapter-graph',async route=>{
    const response=await route.fetch()
    const graph=await response.json()
    Object.assign(graph.chapters[0],{positionX:20,positionY:10})
    await route.fulfill({response,json:graph})
  })
  const start=requests.length
  await page.goto(url+'#/sessions/table')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('story-motion-start',1650)
  async function camera() {
    return page.evaluate(()=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-compose')
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records')
        const get=tx.objectStore('records').get('account:7:story-board:table:chapters:5:camera')
        tx.oncomplete=()=>{db.close();resolve(JSON.parse(get.result??'null'))}
        tx.onabort=()=>reject(tx.error)
      }
    }))
  }
  async function zoom(key){
    await page.keyboard.press(key)
    await page.waitForTimeout(510)
    const result=await camera()
    assert.ok(result?.scale>0,key+': '+JSON.stringify(result))
    return result
  }
  assert.notEqual(await page.evaluate(()=>document.activeElement.tagName),'BODY')
  const up=await zoom('Equal')
  const down=await zoom('Minus')
  assert.ok(Math.abs(up.scale/down.scale-1.15)<.001)
  assert.ok(Math.abs(up.center.x-down.center.x)<.01)
  assert.ok(Math.abs(up.center.y-down.center.y)<.01)
  const pad=await zoom('NumpadAdd')
  assert.ok(Math.abs(pad.scale-up.scale)<.001,JSON.stringify({pad,up}))
  await zoom('NumpadSubtract')
  const blank={x:275,y:476,width:275,height:140}
  const beforeDialog=await page.screenshot({clip:blank})
  await page.keyboard.press('Control+a')
  await page.keyboard.press('Delete')
  await capture('story-motion-confirm',430)
  const confirmation=await page.screenshot({clip:blank})
  assert.ok(!confirmation.equals(beforeDialog),'Delete did not open the confirmation')
  await page.keyboard.press('Equal')
  await page.waitForTimeout(360)
  assert.deepEqual(await camera(),down,'Graph zoomed behind the dialog')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(440)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(370)
  const clip={x:156,y:195,width:173,height:75}
  const chapter=await page.screenshot({clip})
  let release
  const gate=new Promise(resolve=>{release=resolve})
  await page.route(scenes,async route=>{await gate;await route.continue()})
  try {
    const pending=page.waitForRequest(scenes,{timeout:5000})
    await page.mouse.dblclick(255,213,{delay:55})
    await pending
    await capture('story-motion-wait',390)
    const held=await page.screenshot({clip})
    assert.ok(held.equals(chapter),'Chapter disappeared before its children were ready')
  } finally {release()}
  await capture('story-motion-enter',30)
  await capture('story-motion-scenes',780)
  await page.emulateMedia({reducedMotion:'reduce'})
  await page.mouse.dblclick(268,417,{delay:55})
  await capture('story-motion-reduced',900)
  assert.ok(requests.slice(start).includes('GET /sessions/table/scenes/11/block-graph'))
  await page.emulateMedia({reducedMotion:'no-preference'})
  await page.mouse.click(147,311)
  await capture('story-motion-back',620)
  await page.mouse.click(146,311)
  await capture('story-motion-return',780)
  assert.deepEqual(await camera(),down)
  assert.ok((await page.screenshot({clip})).equals(chapter),'Original chapter camera was not restored')
  const beforeEnter=await page.screenshot({clip:blank})
  await page.keyboard.press('Tab')
  await page.waitForTimeout(140)
  await page.keyboard.press('Enter')
  await capture('story-motion-keyboard',500)
  assert.ok(!(await page.screenshot({clip:blank})).equals(beforeEnter),'Enter did not open a node')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(380)
  assert.ok(!requests.slice(start).some(row=>/^(PATCH|DELETE|PUT|POST) \/sessions\/table\//.test(row)))
}
