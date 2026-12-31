import assert from 'node:assert/strict'
import {join} from 'node:path'

export async function timerCreate(page,url,output,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const browser=page.context().browser().browserType().name()
  const origin=url+'#/sessions/table?view=events'
  const endpoint=url+'api/sessions/table/timers'
  const created=[]
  const shot=async label=>page.screenshot({path:join(output,browser+'-timer-'+label+'.png')})
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:55});await page.waitForTimeout(500)}
  page.on('request',req=>{
    if(req.url()===endpoint && req.method()==='POST')created.push(req.postDataJSON())
  })
  const ready=page.waitForResponse(r=>r.url()===endpoint&&r.ok(),{timeout:15000})
  await page.setViewportSize({width:390,height:915})
  await page.goto(origin)
  await ready
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1400)
  await tap(78,88)
  await shot('menu')
  assert.equal(page.url(),origin)
  async function fill(x,y,value){
    await tap(x,y)
    await page.keyboard.press('Control+a')
    await page.waitForTimeout(120)
    await page.keyboard.insertText(value)
    await page.waitForTimeout(300)
  }
  async function submit(){
    const reply=page.waitForResponse(r=>r.url()===endpoint&&r.request().method()==='POST',{timeout:6000})
    await tap(182,438)
    assert.ok((await reply).ok())
    await page.waitForTimeout(550)
    assert.equal(page.url(),origin)
  }
  await fill(88,194,'  Signal  ')
  await tap(53,322)
  await fill(246,268,'02')
  await tap(317,376)
  await shot('public')
  await submit()
  assert.deepEqual(created,[{description:'Signal',durationMs:62000,broadcast:true}])
  await shot('reset')
  await fill(88,194,'Hidden')
  await tap(222,325)
  await submit()
  assert.deepEqual(created[1],{description:'Hidden',durationMs:600000,broadcast:false})
  await page.keyboard.press('Escape')
  await page.waitForTimeout(650)
  await shot('windows')
  await tap(78,88)
  await shot('reopened')
  await tap(317,376)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(78,88)
  await fill(88,194,'Again')
  await submit()
  assert.deepEqual(created[2],{description:'Again',durationMs:600000,broadcast:false})
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  for(const [width,height] of [[834,980],[1440,915],[390,915]]){
    await page.setViewportSize({width,height})
    await page.waitForTimeout(800)
    await shot('layout-'+width)
  }
  assert.equal(created.length,3)
  assert.equal(page.url(),origin)
  const visible=await (await page.request.get(url+'api/public/sessions/DEMO/presentation')).json()
  assert.deepEqual(visible.timers.map(t=>t.description),['Signal'])
  assert.equal(requests.filter(row=>row==='POST /sessions/table/timers').length,3)
  console.log(browser,'Created public and private timers without leaving the session tab')
}
