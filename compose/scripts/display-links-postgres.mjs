import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,newContext,errors,login,sessions,shot,tap}=await sessionFixture(origin,hero,'display-links')
try {
  const gm=await login('guest')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Открытая сцена',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid
  const {session:{displayCode}}=await json(await gm.request.get(room))
  const publicApi=origin+'/api/public/sessions/'+displayCode
  const source=await json(await gm.request.post(origin+'/api/maps',{data:{
    name:'Площадь',document:{version:2,kind:'tiles',width:12,height:8,grid:{visible:true},tiles:[],objects:[]},
  }}))
  const map=await json(await gm.request.post(room+'/maps',{data:{mapId:source.id}}))
  const {display:{revision}}=await json(await gm.request.get(room+'/maps'))
  await json(await gm.request.put(room+'/map-display',{data:{mapId:map.id,visible:true,revision,camera:{fit:false,x:6,y:4,cellPixels:37.5,rotation:90}}}))
  assert.equal((await gm.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})).status(),204)

  await gm.context().grantPermissions(['clipboard-read','clipboard-write'],{origin})
  const masterLive=gm.waitForResponse(r=>r.url().startsWith(room+'/live') && r.ok(),{timeout:20000})
  await gm.goto(origin+'/sessions/'+uuid+'?view=combat')
  await masterLive
  await gm.waitForTimeout(1200)
  await tap(gm,29,89)
  await shot(gm,'panel-before-copy')
  const screenUrl=origin+'/screen/'+displayCode, mapUrl=origin+'/map-screen/'+displayCode
  async function copyAt(x,label,expected) {
    await tap(gm,x,310)
    await shot(gm,label)
    assert.equal(await gm.evaluate(()=>navigator.clipboard.readText()),expected,label)
  }
  await copyAt(166,'copied-screen',screenUrl)
  await copyAt(297,'copied-map',mapUrl)
  await gm.waitForTimeout(1800)

  const currentCount=async()=> (await json(await gm.request.get(room+'/presentation-connections'))).connectedScreens
  async function count(expected) {
    const end=Date.now()+10000
    let current
    do {
      current=await currentCount()
      if(current===expected)return
      await gm.waitForTimeout(120)
    } while(Date.now()<end)
    assert.equal(current,expected)
  }
  // Restrict comparisons to the code and count row. The open buttons can still animate.
  const row=()=>gm.screenshot({clip:{x:20,y:233,width:350,height:31}})
  await count(0)
  const zero=await row()
  const audienceCalls=[]
  async function viewer() {
    const context=await newContext()
    const page=await context.newPage()
    page.on('pageerror',err=>errors.push(err.message))
    page.on('request',req=>{
      const path=new URL(req.url()).pathname
      if(path.startsWith('/api/'))audienceCalls.push(path)
    })
    return page
  }
  async function openDisplay(page) {
    const connected=page.waitForResponse(r=>r.url()===publicApi+'/presentation/events' && r.ok(),{timeout:16000})
    await page.goto(screenUrl)
    await connected
  }
  async function panelCount(expected,screenshot) {
    await count(expected)
    await gm.bringToFront()
    await gm.waitForTimeout(550)
    await shot(gm,screenshot)
    return row()
  }

  const first=await viewer(),second=await viewer()
  await openDisplay(first)
  const one=await panelCount(1,'panel-one')
  assert.notDeepEqual(one,zero,'The panel never showed the first connection')
  await openDisplay(second)
  const two=await panelCount(2,'panel-two')
  assert.notDeepEqual(two,one,'The panel did not update for the second screen')
  const published=second.waitForResponse(async r=>r.url()===publicApi+'/map' && r.ok() &&
    (await r.json()).map?.id===map.id,{timeout:16000})
  await second.goto(mapUrl)
  await published
  await shot(second,'anonymous-map')
  assert.deepEqual(await panelCount(1,'panel-map-excluded'),one,'The map stayed in the display count')
  await first.close()
  assert.deepEqual(await panelCount(0,'panel-closed'),zero,'The panel did not return to zero')
  await second.close()
  assert.ok(audienceCalls.every(path=>!path.startsWith('/api/sessions/') && !path.startsWith('/api/account/')),
    JSON.stringify(audienceCalls))

  const popupPromise=gm.context().waitForEvent('page',{timeout:14000})
  await tap(gm,82,310)
  const popup=await popupPromise
  await popup.waitForURL(screenUrl)
  assert.equal(await popup.evaluate(()=>window.opener),null)
  await popup.close()
  await count(0)

  await gm.bringToFront()
  await gm.evaluate(()=>Object.defineProperty(navigator.clipboard,'writeText',{
    configurable:true,value:()=>Promise.reject(new DOMException('Denied','NotAllowedError')),
  }))
  const center=()=>gm.screenshot({clip:{x:50,y:378,width:290,height:140}})
  const before=await center()
  await tap(gm,166,310)
  await shot(gm,'copy-denied')
  assert.notDeepEqual(await center(),before,'Denied clipboard did not open the address')
  await tap(gm,285,500)
  assert.deepEqual(await center(),before,'Closing the address changed the session controls')
  for(const width of [320,834,1440]) {
    await gm.setViewportSize({width,height:915})
    await gm.waitForTimeout(450)
    await shot(gm,'panel-'+width)
  }
  assert.deepEqual(errors,[])
  console.log('Verified copied public URLs in separate guest contexts, display count 0–1–2–1–0, map excluded and denied clipboard handled')
} finally {
  await browser.close()
}
