import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'
import {testPattern,checkVideo} from './display-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,newContext,requests,errors,login,sessions,shot}=await sessionFixture(origin,hero,'live-materials')
try {
  const gm=await login('guest'),player=await login('owner')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Обсерватория',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid,library=room+'/materials',presentation=room+'/presentation'
  const {chars}=await json(await player.request.get(origin+'/api/chars'))
  assert.equal((await player.request.post(room+'/join',{data:{charId:chars.find(row=>row.uuid===hero).id}})).status(),204)

  const make=entry=>gm.request.post(library,{data:{relations:[],...entry}}).then(json)
  const letter=await make({kind:'note',name:'Записка',content:'Северный вход откроется после заката.',noteStyle:'letter'})
  const picture=await make({kind:'image',name:'План обсерватории',assetId:701})
  const video=await make({kind:'video',name:'Сигнал маяка',assetId:702})
  for(const endpoint of [library,presentation]){
    assert.equal((await player.request.get(endpoint)).status(),403)
  }
  assert.equal((await player.request.put(presentation,{data:{mode:'idle',visible:true}})).status(),403)
  assert.ok(!JSON.stringify(await json(await player.request.get(room))).includes(letter.content))
  // Check that an ordinary session tab also stays in the player's workspace.
  for(const [page,flowId] of [[gm,'session-dm'],[player,'session-player']]) {
    const tutorial=await page.request.put(origin+'/api/account/tutorials',{data:{
      flowId,sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
    assert.equal(tutorial.status(),204)
  }
  const path='/sessions/'+uuid+'?view=materials&material='+letter.id
  await Promise.all([gm.goto(origin+path),player.goto(origin+path)])
  await Promise.all([gm.waitForSelector('canvas'),player.waitForSelector('canvas')])
  const loaded=await json(await gm.request.get(library))
  assert.deepEqual(loaded.materials.map(row=>row.id).sort(),[letter.id,picture.id,video.id].sort())
  await gm.waitForTimeout(1400)
  await shot(gm,'owner-letter')
  await shot(player,'player-private')

  const clip=await testPattern(gm)
  const image=await gm.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=240
    canvas.height=160
    const context=canvas.getContext('2d')
    context.fillStyle='#4eb09a'
    context.fillRect(0,0,240,160)
    context.fillStyle='#373562'
    context.fillRect(14,14,68,31)
    return canvas.toDataURL('image/png').split(',')[1]
  })
  const viewer=await newContext()
  const screen=await viewer.newPage()
  const calls=[]
  let videoReads=0,pictureReads=0
  screen.on('pageerror',error=>errors.push(error.message))
  screen.on('request',req=>{
    if(req.url().startsWith(origin+'/api/'))calls.push(req.method()+' '+req.url())
  })
  await screen.setViewportSize({width:980,height:660})
  await screen.route(picture.assetUrl,route=>{
    pictureReads++
    return route.fulfill({contentType:'image/png',body:Buffer.from(image,'base64'),
      headers:{'access-control-allow-origin':'*','cache-control':'no-store'}})
  })
  await screen.route(video.assetUrl,route=>{
    videoReads++
    const contentType='video/webm'
    const headers={'cache-control':'no-store','accept-ranges':'bytes','access-control-allow-origin':'*'}
    const range=/^bytes=(\d+)-(\d*)$/.exec(route.request().headers().range||'')
    if(!range)return route.fulfill({contentType,body:clip,headers})
    const start=Number(range[1]),end=Math.min(range[2]?Number(range[2]):clip.length-1,clip.length-1)
    if(start>end)return route.fulfill({status:416,headers:{...headers,'content-range':'bytes */'+clip.length}})
    return route.fulfill({status:206,contentType,body:clip.subarray(start,end+1),
      headers:{...headers,'content-range':`bytes ${start}-${end}/${clip.length}`}})
  })
  let state=await json(await gm.request.get(presentation))
  const api=origin+'/api/public/sessions/'+state.displayCode+'/presentation'
  const address=origin+'/screen/'+state.displayCode
  const screenRead=predicate=>screen.waitForResponse(async response=>response.url()===api && response.ok() &&
    predicate(await response.json().catch(()=>({}))),{timeout:14000})
  const defaults={mode:'material',visible:true,showHealth:false,healthDisplay:'words',
    showGraveyard:false,displayScale:100,effect:'none',transition:'cut',broadcastMusic:false}
  async function publish(material,changes={}) {
    state=await json(await gm.request.put(presentation,{data:{...defaults,materialId:material.id,...changes,
      expectedRevision:state.revision,expectedMaterialVersion:material.editVersion}}))
    return state
  }
  async function projection(response) {
    const reply=await response
    assert.match(reply.headers()['cache-control'],/no-store/i)
    const data=await reply.json()
    if(data.material) {
      for(const field of ['assetId','editVersion','relations'])assert.ok(!(field in data.material))
    }
    return data
  }
  async function expectInk(x,y,rgb,label) {
    const deadline=Date.now()+8000
    let sample
    do {
      const screenshot=await screen.screenshot()
      sample=await screen.evaluate(async ({encoded,x,y})=>{
        const image=new Image()
        image.src='data:image/png;base64,'+encoded
        await image.decode()
        const canvas=document.createElement('canvas'),context=canvas.getContext('2d')
        canvas.width=image.width
        canvas.height=image.height
        context.drawImage(image,0,0)
        return Array.from(context.getImageData(x,y,1,1).data).slice(0,3)
      },{encoded:screenshot.toString('base64'),x,y})
      if(rgb.every((value,index)=>Math.abs(value-sample[index])<6)) {
        await shot(screen,label)
        return
      }
      await screen.waitForTimeout(120)
    } while(Date.now()<deadline)
    await shot(screen,label+'-unexpected')
    assert.fail(label+' '+JSON.stringify(sample))
  }
  assert.equal((await json(await screen.request.get(api))).material,undefined)
  await publish(letter)
  const connected=screenRead(data=>data.material?.id===letter.id)
  await screen.goto(address)
  assert.equal((await projection(connected)).material.content,letter.content)
  await expectInk(900,600,[238,231,215],'public-letter')

  const showingPicture=screenRead(data=>data.material?.id===picture.id)
  await publish(picture)
  assert.equal((await projection(showingPicture)).material.assetUrl,picture.assetUrl)
  await expectInk(490,320,[78,176,154],'public-image')
  assert.equal(pictureReads,1)

  const showingVideo=screenRead(data=>data.material?.id===video.id)
  await publish(video)
  assert.equal((await projection(showingVideo)).material.assetUrl,video.assetUrl)
  try {
    const control=screen.locator('video')
    await control.waitFor({state:'visible',timeout:6000})
    await control.evaluate(el=>{
      el.muted=true
      return Promise.race([el.play(),new Promise((_,reject)=>setTimeout(()=>reject(new Error('Playback did not start')),6500))])
    })
    await checkVideo(screen)
    await screen.waitForFunction(()=>document.querySelector('video')?.currentTime>.2,null,{timeout:8500})
  } catch(error) {
    await shot(screen,'video-unavailable')
    const status=await screen.evaluate(()=>{
      const video=document.querySelector('video')
      return video?{readyState:video.readyState,networkState:video.networkState,error:video.error?.message}:null
    })
    throw new Error('Public video failed after '+videoReads+' media requests: '+JSON.stringify(status),{cause:error})
  }
  const viewed=await screen.locator('video').elementHandle()
  assert.ok(videoReads>0)
  const position=await viewed.evaluate(player=>{player.pause();return player.currentTime})
  await shot(screen,'video-paused')
  const readsWhilePaused=videoReads
  const revision=state.revision
  const updated=screenRead(data=>data.revision>revision && data.displayScale===125)
  await publish(video,{displayScale:125,effect:'snow',transition:'fade'})
  await projection(updated)
  await screen.waitForTimeout(850)
  assert.ok(await screen.evaluate(({node,position})=>document.querySelector('video')===node && node.paused &&
    Math.abs(node.currentTime-position)<.12,{node:viewed,position}),'Changing appearance restarted or resumed paused video')
  assert.equal(videoReads,readsWhilePaused)
  await shot(screen,'video-same-position')

  const lost=screen.waitForEvent('requestfailed',{predicate:req=>req.url()===api,timeout:14000})
  const refuse=route=>route.abort('failed')
  await screen.route(api,refuse)
  await lost
  await screen.waitForFunction(()=>document.querySelector('video')==null,null,{timeout:4500})
  assert.ok(await viewed.evaluate(node=>!node.isConnected && !node.hasAttribute('src')))
  await expectInk(490,300,[0,0,0],'connection-lost')

  await publish(letter)
  const recovered=screenRead(data=>data.material?.id===letter.id)
  await screen.unroute(api,refuse)
  assert.equal((await projection(recovered)).material.content,letter.content)
  await expectInk(900,600,[238,231,215],'reconnected-new-letter')
  assert.equal(await screen.locator('video').count(),0)
  assert.equal(videoReads,readsWhilePaused,'Recovery requested the previous video')

  const hidden=screenRead(data=>!data.visible)
  await publish(letter,{visible:false})
  assert.equal((await projection(hidden)).material,undefined)
  await expectInk(490,300,[0,0,0],'blackout')
  assert.equal((await json(await gm.request.get(presentation))).material.content,letter.content)

  const reveal=screenRead(data=>data.material?.id===letter.id)
  await publish(letter)
  await projection(reveal)
  await expectInk(900,600,[238,231,215],'letter-revealed')
  const revoked=screenRead(data=>data.material==null)
  assert.equal((await gm.request.delete(library+'/'+letter.id+'?expectedVersion='+encodeURIComponent(letter.editVersion))).status(),204)
  assert.equal((await projection(revoked)).material,undefined)
  await expectInk(900,600,[0,0,0],'material-revoked')

  assert.ok(calls.includes('GET '+api+'/events'))
  assert.ok(calls.every(call=>call.startsWith('GET '+api) ||
    [origin+'/api/user/checkAuth',origin+'/api/sources'].some(path=>call==='GET '+path)),JSON.stringify(calls))
  assert.ok(!requests.some(r=>r.startsWith('owner ') && r.includes('/materials')))
  assert.deepEqual(errors,[])
  console.log('Verified role boundaries, real material switching, pause preserved, reconnect to a new letter and blackout or removal')
} finally {
  await browser.close()
}
