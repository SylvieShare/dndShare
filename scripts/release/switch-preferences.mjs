import assert from 'node:assert/strict'
import path from 'node:path'

// The two bundles share a browser profile and an origin. Only the clients may write storage.
async function profile(browser,origin,run) {
  assert.equal(new URL(origin).hostname,'localhost')
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:1440,height:940}})
  const errors=[]
  context.on('page',page=>page.on('pageerror',error=>errors.push(error.message)))
  context.setDefaultTimeout(15000)
  await context.route(/^https:/,route=>route.abort())
  try {
    await run(context)
    assert.deepEqual(errors,[])
  } finally {await context.close()}
}

async function open(context,url) {
  const page=await context.newPage()
  await page.goto(url)
  return page
}

async function records(page,keys) {
  return page.evaluate(names=>new Promise((resolve,reject)=>{
    const open=indexedDB.open('dndshare-compose')
    open.onupgradeneeded=()=>open.transaction.abort()
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const tx=db.transaction('records','readonly')
      const rows=names.map(key=>tx.objectStore('records').get(key))
      tx.oncomplete=()=>{db.close();resolve(rows.map(row=>JSON.parse(row.result??'null')))}
      tx.onabort=()=>{db.close();reject(tx.error)}
    }
  }),keys)
}

async function restored(page,keys) {
  await page.waitForSelector('canvas')
  await page.waitForFunction(async ()=>(await indexedDB.databases()).some(db=>db.name==='dndshare-compose'))
  for(let i=0;i<80;i++){
    const rows=await records(page,keys)
    if(rows.every(row=>row!==null))return rows
    await page.waitForTimeout(150)
  }
  throw Error('Missing Compose records: '+keys.join(', '))
}

const originals=(page,keys)=>page.evaluate(names=>names.map(key=>localStorage.getItem(key)),keys)
const shot=(page,output,name)=>page.screenshot({path:path.join(output,name+'.png')})
const writes=requests=>requests.filter(line=>!line.startsWith('GET '))

export async function recoverGuestChoices(browser,origin,output,requests,selectClient) {
  await profile(browser,origin,async context=>{
    const url=origin+'/handbook'
    const keys=['dndshare.gameContext.sourceVersionId','dndshare.handbook.contentSourceIds']
    const target=['guest:edition','guest:handbook:books:2']
    selectClient('split')
    const vue=await open(context,url)
    await vue.getByTitle('D&D 5e · 2014').first().click()
    await vue.locator('button').filter({hasText:'2024'}).last().click()
    await vue.getByTitle('D&D 5e · 2024').first().waitFor()
    await vue.getByText('Расы',{exact:true}).first().click()
    await vue.getByTitle('Фильтр по источникам').click()
    await vue.getByTitle('Книга игрока').first().click()
    await vue.waitForFunction(key=>localStorage.getItem(key)==='[1]',keys[1])
    const baseline=await originals(vue,keys)
    assert.deepEqual(baseline,['2','[1]'])
    await shot(vue,output,'vue-guest-books')
    await vue.close()
    selectClient('primary')
    const app=await open(context,url)
    const [edition,books]=await restored(app,target)
    assert.equal(edition.sourceVersionId,2)
    assert.equal(edition.version,'2024')
    assert.deepEqual(books,[1])
    assert.deepEqual(await originals(app,keys),baseline)
    await shot(app,output,'actual-guest-books')
    await app.close()
    selectClient('split')
    const rollback=await open(context,url)
    await rollback.getByTitle('D&D 5e · 2024').first().waitFor()
    assert.deepEqual(await originals(rollback,keys),baseline)
    assert.deepEqual(await records(rollback,target),[edition,books])
    assert.deepEqual(writes(requests),[])
    console.log('Guest edition and selected book survived Vue → Compose → Vue')
  })
}

async function drag(page,x,y,toX,toY) {
  await page.mouse.move(x,y)
  await page.mouse.down()
  await page.mouse.move(toX,toY,{steps:14})
  await page.mouse.up()
}

export async function recoverMasterWorkspace(browser,origin,output,requests,selectClient) {
  await profile(browser,origin,async context=>{
    const map=origin+'/maps/editor?id=library'
    const session=origin+'/sessions/table'
    const keys=['dndshare.maps.force-lod','session-workspace:v1:table','nested-graph:view:blocks:table:11',
      'dnd-share:session-timer-windows:v1:table','chapter-graph:last-arc:table','dnd-share:session-primary-view:v1:table']
    const target=['account:7:story-position:table','account:7:story-board:table:blocks:11:camera']
    const timerKey='account:7:timer-positions:table'
    const timer={id:81,description:'Портал',paused:true,durationMs:600000,remainingMs:300000}
    const timerWrites=[]
    await context.route(origin+'/api/sessions/table/timers**',route=>{
      if(route.request().method()!=='GET')timerWrites.push(route.request().method())
      return route.fulfill({json:{timers:[timer],serverTime:Date.now()}})
    })
    selectClient('split')
    const vue=await open(context,map)
    await vue.getByText('Нагрузка',{exact:true}).first().click()
    await vue.getByText('Всегда использовать LOD-модели',{exact:true}).first().click()
    await vue.waitForFunction(key=>localStorage.getItem(key)==='true',keys[0])
    await vue.goto(session+'?view=story')
    const chapter=vue.getByText('Архив',{exact:true}).first()
    await chapter.waitFor()
    const head=vue.locator('.session-timer-card-head').first()
    // During Vue's entry animation the header can already be visible but
    // still covered by the outgoing pane. Wait for a real pointer target.
    await head.hover({position:{x:70,y:15}})
    await vue.mouse.down()
    try {
      await vue.locator('.session-timer-card--dragging').waitFor({timeout:3000})
      await vue.mouse.move(930,295,{steps:14})
    } finally {await vue.mouse.up()}
    await vue.waitForFunction(key=>!!localStorage.getItem(key),keys[3])
    await chapter.dblclick()
    await vue.getByText('Встреча в гавани',{exact:true}).first().dblclick()
    await vue.getByText('Первый шаг',{exact:true}).first().waitFor()
    await vue.keyboard.press('Equal')
    await vue.waitForFunction(key=>JSON.parse(localStorage.getItem(key))?.zoom>1,keys[2])
    const baseline=await originals(vue,keys)
    const [,workspace,sourceCamera,timers,arc,primary]=baseline
    assert.deepEqual(JSON.parse(workspace),{mode:'scenes',level:'blocks',chapterId:1,sceneId:11})
    assert.equal(arc,'5')
    assert.equal(primary,'story')
    const point=JSON.parse(timers)['81']
    assert.ok(point.x>700 && point.y>180)
    await shot(vue,output,'vue-workspace')
    await vue.close()
    // Vue synchronizes the synthetic party roster on its first visit. No later
    // cutover or navigation should repeat that write or edit the graph.
    assert.ok(writes(requests).every(line=>line==='PATCH /sessions/table/encounter'))
    const start=requests.length
    selectClient('primary')
    const app=await open(context,session)
    const [position,camera]=await restored(app,target)
    assert.deepEqual(position,{arc:5,chapter:1,scene:11})
    assert.equal(camera.scale,JSON.parse(sourceCamera).zoom)
    // The full-window Vue pan must lose the sidebar and ancestor strip offsets.
    // On the 1440 × 940 fixture the whole 640 × 432 block graph fits at 115%.
    assert.ok(camera.center.x>405 && camera.center.x<480 && camera.center.y>230 && camera.center.y<315,
      'Unexpected visible world center '+JSON.stringify(camera))
    await shot(app,output,'actual-workspace')
    await drag(app,point.x+60,point.y+25,point.x-50,point.y+135)
    const [moved]=await restored(app,[timerKey])
    assert.ok(Math.abs(moved['81'].x-point.x+110)<3 && Math.abs(moved['81'].y-point.y-110)<3)
    await app.goto(map)
    assert.deepEqual(await restored(app,['device:maps:force-lod']),[true])
    assert.deepEqual(await originals(app,keys),baseline)
    await app.close()
    assert.deepEqual(writes(requests.slice(start)),[])
    selectClient('split')
    const rollback=await open(context,session)
    await rollback.getByText('Первый шаг',{exact:true}).first().waitFor()
    assert.deepEqual(await records(rollback,[...target,timerKey]),[position,camera,moved])
    await shot(rollback,output,'vue-workspace-rollback')
    await rollback.close()
    selectClient('primary')
    const again=requests.length
    const reopened=await context.newPage()
    const graph=reopened.waitForResponse(r=>r.url()===origin+'/api/sessions/table/scenes/11/block-graph' && r.ok())
    await reopened.goto(session)
    await graph
    await reopened.waitForSelector('canvas')
    await reopened.waitForTimeout(600)
    await shot(reopened,output,'actual-workspace-reopened')
    assert.deepEqual(await records(reopened,[...target,timerKey]),[position,camera,moved])
    assert.deepEqual(writes(requests.slice(again)),[])
    assert.deepEqual(timerWrites,[])
    console.log('Restored actual Vue workspace, model preference, camera and timer across rollback and re-entry')
  })
}
