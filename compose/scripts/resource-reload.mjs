import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {fixtureServer} from './fixture-server.mjs'
import {databaseBrowser} from './postgres-session.mjs'
import {waitForCanvasLabel} from './canvas-actions.mjs'

// Real browser navigation while the departing Wasm instance is loading art.
// No injected JS, request interception or filtering of page errors.
const api=fixtureApi(true)
const pending=new Set()
let delayed=true
const server=fixtureServer(api,{deferAsset(path,response,send){
  if(!delayed||!path.includes('composeResources/')||!path.includes('/drawable/'))return send()
  pending.add(response)
  const timer=setTimeout(send,550)
  response.once('close',()=>{clearTimeout(timer);pending.delete(response)})
}})
await new Promise((ok,fail)=>server.once('error',fail).listen(0,'127.0.0.1',ok))
const origin='http://127.0.0.1:'+server.address().port
let browser
try{
  browser=(await databaseBrowser(origin,'resource-reload')).browser
  const page=await browser.newPage({viewport:{width:390,height:915},locale:'ru-RU',serviceWorkers:'block'})
  const errors=[]
  page.on('pageerror',error=>errors.push([error.name,error.message,error.stack?.slice(0,350)]))
  page.on('response',response=>{if(response.status()>=400)errors.push(response.status()+' '+response.url())})
  await page.goto(origin+'/#/char/hero?tab=personality')
  let interrupted=0
  for(let i=0;i<12;i++){
    await page.waitForSelector('canvas')
    await page.waitForTimeout([30,60,90,280][i%4])
    for(let n=0;n<12&&!pending.size;n++)await page.waitForTimeout(35)
    if(pending.size)interrupted++
    if(i===11)delayed=false
    await page.reload({waitUntil:'domcontentloaded'})
  }
  await page.waitForSelector('canvas')
  if(errors.length)console.error('Page errors',errors.length,errors[0])
  await waitForCanvasLabel(page,{x:151,y:32,width:97,height:30},30)
  await page.waitForTimeout(600)
  await page.screenshot({path:'build/reload-'+browser.browserType().name()+(process.argv.includes('--dev')?'-dev':'-dist')+'.png'})
  await page.mouse.click(72,414,{delay:50})
  await waitForCanvasLabel(page,{x:16,y:692,width:217,height:45})
  const chooser=page.waitForEvent('filechooser',{timeout:5000})
  await page.mouse.click(138,811,{delay:50})
  assert.equal((await chooser).isMultiple(),false)
  console.log('Navigated with active drawable requests',interrupted,'of 12')
  assert.ok(interrupted>=3,'Did not exercise overlap with resource loading')
  assert.deepEqual(errors,[])
  assert.equal(api.requests.filter(r=>r.startsWith('PATCH /char/hero/data')).length,0)
}finally{
  await browser?.close()
  server.closeAllConnections()
  await new Promise(resolve=>server.close(resolve))
}
