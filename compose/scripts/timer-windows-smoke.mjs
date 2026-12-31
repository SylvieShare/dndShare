import {returnBeforeFrame} from './foreground-return.mjs'
import assert from 'node:assert/strict'

export async function timerWindowsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/sessions/table/timers'
  const timer={id:81,description:'Портал закроется',paused:true,broadcast:true,durationMs:600000,remainingMs:300000}
  const actions=[]
  let removed=false
  await page.route(endpoint+'**',async route=>{
    const req=route.request()
    const body=req.postDataJSON()
    if(req.method()==='GET') return route.fulfill({json:{timers:removed?[]:[timer],serverTime:Date.now()}})
    actions.push([req.method(),req.url().slice(endpoint.length),body])
    if(req.method()==='DELETE')removed=true
    else if(body.action==='resume')timer.paused=false
    else if(body.action==='pause')timer.paused=true
    else timer.remainingMs+=body.amountMs*(body.action==='add'?1:-1)
    await route.fulfill({json:{timer,serverTime:Date.now()}})
  })
  await page.evaluate(()=>new Promise((resolve,reject)=>{
    localStorage.setItem('dnd-share:session-timer-windows:v1:table','{"81":{"x":330,"y":240},"82":{"x":0,"y":1}}')
    history.replaceState(null,'','#/sessions/table?view=events')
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
  }))
  const open=async(width,height,name)=>{
    await page.setViewportSize({width,height})
    await page.reload()
    await page.waitForSelector('canvas')
    await capture(name,2100)
  }
  await open(1280,900,'timer-window')
  await page.mouse.move(400,265)
  await page.mouse.down()
  await page.mouse.move(680,365,{steps:15})
  await page.mouse.up()
  await capture('timer-window-moved',750)
  const saved=await page.evaluate(()=>new Promise((resolve,reject)=>{
    const db=indexedDB.open('dndshare-compose',1)
    db.onerror=()=>reject(db.error)
    db.onsuccess=()=>{
      const read=db.result.transaction('records').objectStore('records').get('account:7:timer-positions:table')
      read.onsuccess=()=>{db.result.close();resolve(JSON.parse(read.result??'null'))}
      read.onerror=()=>reject(read.error)
    }
  }))
  assert.ok(saved?.['81']?.x>560 && saved['81'].y>300,JSON.stringify(saved))
  assert.deepEqual(Object.keys(saved),['81'])
  assert.deepEqual(actions,[])
  await open(390,915,'timer-window-compact')
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  await tap(346,367)
  await capture('timer-window-controls')
  await tap(268,418)
  await tap(268,418)
  await tap(334,469)
  await tap(120,469)
  assert.deepEqual(actions,[
    ['PATCH','/81',{action:'resume'}],['PATCH','/81',{action:'pause'}],
    ['PATCH','/81',{action:'add',amountMs:300000}],['PATCH','/81/subtract',{amountMs:300000}]
  ])
  await tap(345,418)
  await capture('timer-window-confirm')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(480)
  assert.equal(removed,false)
  await tap(345,418)
  await tap(287,512)
  assert.equal(removed,true)
  assert.deepEqual(actions.at(-1).slice(0,2),['DELETE','/81'])
  await capture('timer-window-empty')
  // The server expires the timer while the tab has no rendering frame.
  // Emit both visibility events in one JS task so Compose cannot render between them.
  removed=false
  Object.assign(timer,{paused:false,remainingMs:300000,endsAt:Date.now()+300000})
  await open(390,915,'timer-before-return')
  const expiredPixels=async()=>{
    const shot=await page.screenshot({clip:{x:159,y:369,width:126,height:25}})
    return page.evaluate(async data=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas')
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,image.width,image.height).data
      let red=0
      for(let i=0;i<pixels.length;i+=4)
        if(pixels[i]>150 && pixels[i]>pixels[i+2]+50 && pixels[i]>pixels[i+1]+50)red++
      return red
    },shot.toString('base64'))
  }
  assert.equal(await expiredPixels(),0)
  const before=actions.length
  Object.assign(timer,{remainingMs:0,endsAt:Date.now()-1000,completed:true})
  const refreshed=page.waitForResponse(r=>r.url()===endpoint && r.request().method()==='GET',{timeout:5000})
  await returnBeforeFrame(page)
  await refreshed
  await capture('timer-after-return',650)
  assert.ok(await expiredPixels()>30,'Expired timer must be visibly red after return')
  assert.equal(actions.length,before)
  const start=requests.length
  await page.goto(url+'#/sessions/mail')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('timer-window-player',1700)
  assert.ok(requests.slice(start).includes('GET /sessions/mail'))
  assert.ok(!requests.slice(start).includes('GET /sessions/mail/timers'))
}
