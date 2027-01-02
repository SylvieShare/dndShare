import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {returnBeforeFrame} from './foreground-return.mjs'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,newContext,errors,login,sessions,shot}=await sessionFixture(origin,hero,'map-screen')
try {
  const gm=await login('guest'),player=await login('owner')
  const session=await json(await gm.request.post(sessions,{data:{name:'Переправа',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+session.uuid,maps=room+'/maps',settings=room+'/map-display'
  const {chars}=await json(await player.request.get(origin+'/api/chars'))
  assert.equal((await player.request.post(room+'/join',{data:{charId:chars[0].id}})).status(),204)
  const {session:{displayCode}}=await json(await gm.request.get(room))
  const snapshot=origin+'/api/public/sessions/'+displayCode+'/map'
  const screenUrl=origin+'/map-screen/'+displayCode
  const scene={version:2,kind:'tiles',width:12,height:8,grid:{visible:true},tiles:[],objects:[]}
  const camera={fit:false,x:6,y:4,cellPixels:37.5,rotation:90}
  async function create(name) {
    const source=await json(await gm.request.post(origin+'/api/maps',{data:{name,document:scene}}))
    return json(await gm.request.post(maps,{data:{mapId:source.id}}))
  }
  async function edit(id,patches) {
    const {maps: current}=await json(await gm.request.get(maps))
    const {revision}=current.find(map=>map.id===id)
    const result=await gm.request.patch(maps+'/'+id,{data:{baseVersion:revision,mutationId:randomUUID(),patches}})
    assert.ok(result.ok(),await result.text())
  }
  async function publish(id,visible=true) {
    const {display:{revision}}=await json(await gm.request.get(maps))
    return json(await gm.request.put(settings,{data:{mapId:id,visible,camera,revision}}))
  }
  const first=await create('Переправа'),second=await create('Дозорная башня')
  const token=(id,x,y,color,flags={})=>({id,kind:'marker',name:id,x,y,color,size:1,...flags})
  const traveler=token('traveler',5.5,3.5,'#48dd87')
  const hidden=token('hidden',4.5,4.5,'#fa30fa',{hidden:true})
  const physical=token('physical',7.5,5.5,'#fa30fa',{physical:true})
  const sentry=token('sentry',7.5,5.5,'#4888ff')
  const place=(value)=>({op:'set',path:['state','tokens'],value})
  await edit(first.id,[place([traveler,hidden,physical])])
  await edit(second.id,[place([sentry])])
  await publish(first.id)
  assert.equal((await player.request.get(maps)).status(),403)
  const {display:{revision}}=await json(await gm.request.get(maps))
  assert.equal((await player.request.put(settings,{data:{mapId:first.id,visible:false,camera,revision}})).status(),403)
  const viewer=await newContext()
  const screen=await viewer.newPage()
  const calls=[]
  screen.on('pageerror',err=>errors.push(err.message))
  screen.on('request',req=>{
    const route=new URL(req.url()).pathname
    if(route.startsWith('/api/'))calls.push(req.method()+' '+route)
  })
  await screen.setViewportSize({width:900,height:600})
  const response=(predicate,timeout=14000)=>screen.waitForResponse(async r=>
    r.url()===snapshot && r.ok() && predicate(await r.json().catch(()=>({}))),{timeout})
  async function pixels() {
    return screen.evaluate(async encoded=>{
      const image=new Image()
      image.src='data:image/png;base64,'+encoded
      await image.decode()
      const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
      canvas.width=image.width
      canvas.height=image.height
      ctx.drawImage(image,0,0)
      const rgba=ctx.getImageData(0,0,image.width,image.height).data
      const samples={green:{n:0,x:0,y:0},blue:{n:0,x:0,y:0},forbidden:{n:0,x:0,y:0}}
      let lit=0
      for(let i=0;i<rgba.length;i+=4) {
        const r=rgba[i],g=rgba[i+1],b=rgba[i+2]
        if(Math.max(r,g,b)>12)lit++
        const key=r===72 && g===221 && b===135?'green':
          r===72 && g===136 && b===255?'blue':
          r===250 && g===48 && b===250?'forbidden':''
        if(!key)continue
        samples[key].n++
        samples[key].x+=i/4%image.width
        samples[key].y+=Math.floor(i/4/image.width)
      }
      for(const point of Object.values(samples))if(point.n){
        point.x/=point.n
        point.y/=point.n
      }
      return {...samples,lit}
    },(await screen.screenshot()).toString('base64'))
  }
  async function frame(name,predicate) {
    let report
    const end=Date.now()+10000
    do {
      report=await pixels()
      if(predicate(report)) {
        await shot(screen,name)
        return report
      }
      await screen.waitForTimeout(120)
    } while(Date.now()<end)
    await shot(screen,name+'-failed')
    assert.fail(name+' '+JSON.stringify(report))
  }
  const initial=response(data=>data.map?.id===first.id)
  await screen.goto(screenUrl)
  const firstFrame=await (await initial).json()
  assert.equal(firstFrame.display.camera.cellPixels,37.5)
  assert.deepEqual(firstFrame.map.state.tokens.map(row=>row.id),['traveler'])
  const start=await frame('calibrated',p=>p.green.n>350 && p.forbidden.n===0)
  assert.ok(Math.abs(start.green.x-(450+18.75))<1 && Math.abs(start.green.y-(300-18.75))<1,JSON.stringify(start))
  for(const [width,height] of [[834,700],[390,680]]) {
    await screen.setViewportSize({width,height})
    await frame('calibrated-'+width,p=>p.green.n===start.green.n && !p.forbidden.n
      && Math.abs(p.green.x-start.green.x-(width-900)/2)<1
      && Math.abs(p.green.y-start.green.y-(height-600)/2)<1)
  }
  await screen.setViewportSize({width:900,height:600})
  const moved=response(data=>data.map?.state.tokens[0]?.x===6.5)
  await edit(first.id,[place([{...traveler,x:6.5},hidden,physical])])
  await moved
  await frame('token-moved',p=>p.green.n===start.green.n && Math.abs(p.green.y-start.green.y-37.5)<1
    && Math.abs(p.green.x-start.green.x)<1 && !p.forbidden.n)
  const switched=response(data=>data.map?.id===second.id)
  await publish(second.id)
  await switched
  await frame('switched',p=>p.blue.n>350 && !p.green.n)

  // Hold a visible snapshot and a new authorization separately while the master blacks out the map.
  for(const [name,wake] of [
    ['foreground',()=>returnBeforeFrame(screen)],
    ['online',()=>screen.evaluate(()=>window.dispatchEvent(new Event('online')))],
  ]) {
    const previousRead=Promise.withResolvers(),previousReply=Promise.withResolvers()
    const resumedRead=Promise.withResolvers(),resumedReply=Promise.withResolvers()
    let intercepted=0
    const hold=async route=>{
      const previous=intercepted++===0
      const reply=await route.fetch()
      const observed=previous?previousRead:resumedRead
      observed.resolve(await reply.json())
      await (previous?previousReply:resumedReply).promise
      await route.fulfill({response:reply}).catch(()=>{}) // A cancelled read can no longer be delivered.
    }
    const read=(observed,reason)=>Promise.race([
      observed.promise,screen.waitForTimeout(9000).then(()=>assert.fail(reason)),
    ])
    await screen.route(snapshot,hold)
    try {
      assert.equal((await read(previousRead,'No visible refresh')).display.visible,true)
      await publish(second.id,false)
      await wake()
      await frame(name+'-awaiting-authorization',p=>!p.green.n && !p.blue.n)
      assert.equal((await read(resumedRead,'No renewed map request')).display.visible,false)
      previousReply.resolve()
      await screen.waitForTimeout(450)
      await frame(name+'-ignore-previous-map-response',p=>!p.green.n && !p.blue.n)
      const confirmed=response(data=>data.display.visible===false && data.map===null)
      resumedReply.resolve()
      await confirmed
      await frame(name+'-blackout-confirmed',p=>p.lit===0)
    } finally {
      previousReply.resolve()
      resumedReply.resolve()
      await screen.unroute(snapshot,hold)
    }
    const visibleAgain=response(data=>data.map?.id===second.id)
    await publish(second.id)
    await visibleAgain
    await frame(name+'-display-restored',p=>p.blue.n>350 && !p.green.n)
  }

  // Keep the API real. Only the screen loses transport; edits continue in the master context.
  const failed=screen.waitForEvent('requestfailed',{predicate:r=>r.url()===snapshot,timeout:14000})
  const interrupt=route=>route.abort('failed')
  await screen.route(snapshot,interrupt)
  await failed
  await frame('disconnected',p=>!p.green.n && !p.blue.n)
  await publish(first.id)
  const resumed=response(data=>data.map?.id===first.id)
  await screen.unroute(snapshot,interrupt)
  await resumed
  await frame('reconnected',p=>p.green.n>350 && !p.blue.n && Math.abs(p.green.y-start.green.y-37.5)<1)
  const blackout=response(data=>data.display.visible===false && data.map===null)
  await publish(first.id,false)
  await blackout
  await frame('blackout',p=>p.lit===0)
  const reopened=response(data=>data.map?.id===first.id)
  await publish(first.id)
  await reopened
  await frame('before-revocation',p=>p.green.n>350 && !p.blue.n)
  const retired=screen.waitForResponse(r=>r.url()===snapshot && r.status()===404,{timeout:14000})
  assert.equal((await gm.request.delete(sessions+'/'+session.id)).status(),204)
  await retired
  await frame('revoked',p=>!p.green.n && !p.blue.n)
  assert.ok(calls.includes('GET /api/public/sessions/'+displayCode+'/map-events'))
  assert.ok(calls.every(call=>call.startsWith('GET /api/public/sessions/'+displayCode+'/') ||
    ['GET /api/user/checkAuth','GET /api/sources'].includes(call)),JSON.stringify(calls))
  assert.deepEqual(errors,[])
  console.log('Verified master and player permissions, calibrated projection, foreground and online renewal, repair after blackout and revoked code')
} finally {
  await browser.close()
}
