import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,newContext,requests,errors,login,sessions,shot}=await sessionFixture(origin,hero,'combat-display')
try {
  const gm=await login('guest'),player=await login('owner'),peer=await login('peer')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Рубеж',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid,board=room+'/encounter',presentation=room+'/presentation'
  async function join(page,expected){
    const {chars}=await json(await page.request.get(origin+'/api/chars'))
    const actor=expected?chars.find(row=>row.uuid===expected):chars[0]
    assert.ok(actor)
    assert.equal((await page.request.post(room+'/join',{data:{charId:actor.id,replaceExisting:false}})).status(),204)
    return actor
  }
  const owner=await join(player,hero),second=await join(peer)
  async function change(...edits){
    const base=await json(await gm.request.get(board))
    return json(await gm.request.patch(board,{data:{baseVersion:base.version,mutationId:randomUUID(),
      patches:edits.map(([path,value])=>({op:'set',path:[path],value}))}}))
  }
  const participants=[{uid:'p-'+owner.id,type:'player',charId:owner.id,position:'combat',initiative:18},
    {uid:'p-'+second.id,type:'player',charId:second.id,position:'combat',initiative:14},
    {uid:'sentry',type:'npc',position:'combat',initiative:12,hpCurrent:0,override:{name:'Страж',hp:30}},
    {uid:'reserve',type:'npc',position:'reserve',initiative:10,override:{name:'Резерв',hp:18}}]
  await change(['combatants',participants],['active',true],['round',1],['turnIndex',0])
  const setup={mode:'combat',visible:true,showHealth:true,healthDisplay:'numbers',showGraveyard:true,
    displayScale:100,effect:'none',transition:'cut',broadcastMusic:false}
  const {session}=await json(await gm.request.get(room))
  const {displayCode}=await json(await gm.request.put(presentation,{data:setup}))
  assert.match(displayCode,/^[A-Z0-9]{3}-[A-Z0-9]{3}$/i)
  const denied=await player.request.put(presentation,{data:{...setup,visible:false}})
  assert.equal(denied.status(),403)
  const context=await newContext('block')
  const screen=await context.newPage()
  const address=origin+'/screen/'+displayCode,api=origin+'/api/public/sessions/'+displayCode
  const screenCalls=[]
  screen.on('pageerror',error=>errors.push(error.message))
  screen.on('request',req=>{
    if(req.url().startsWith(origin+'/api/'))screenCalls.push(req.method()+' '+req.url())
  })
  await screen.setViewportSize({width:1280,height:800})
  const render=async(path,predicate)=>{
    const response=await screen.waitForResponse(async response=>{
      if(response.url()!==api+path || !response.ok())return false
      return predicate(await response.json().catch(()=>({})))
    },{timeout:14000})
    const data=await response.json()
    await screen.waitForSelector('canvas')
    await screen.waitForTimeout(800)
    return data
  }
  const opened=render('/encounter',data=>data.currentUid==='p-'+owner.id)
  await Promise.all([screen.goto(address),gm.goto(origin+'/sessions/'+uuid+'?view=combat'),
    player.goto(origin+'/sessions/'+uuid),peer.goto(origin+'/sessions/'+uuid)])
  const first=await opened
  assert.deepEqual(first.combatants.map(row=>row.uid),participants.slice(0,3).map(row=>row.uid))
  assert.equal(first.combatants[2].health.kind,'down')
  assert.equal(first.combatants[2].health.current,0)
  assert.ok(first.combatants.every(row=>!('initiative' in row) && !('note' in row)))
  await shot(screen,'current-turn')
  const showingNext=render('/encounter',data=>data.currentUid==='p-'+second.id)
  await change(['turnIndex',1])
  await showingNext
  await shot(screen,'next-turn')
  const hiddenHealth=render('/encounter',data=>data.currentUid==='p-'+second.id && data.combatants.every(row=>row.health.current==null))
  await json(await gm.request.put(presentation,{data:{...setup,showHealth:false}}))
  await hiddenHealth
  await shot(screen,'health-hidden')
  const resumed=render('/encounter',data=>data.currentUid==='p-'+second.id)
  await screen.reload()
  await resumed
  await shot(screen,'reopened')
  const blackout=render('/presentation',data=>data.visible===false)
  await json(await gm.request.put(presentation,{data:{...setup,visible:false}}))
  await blackout
  const bytes=await screen.screenshot()
  const nonBlack=await screen.evaluate(async encoded=>{
    const image=new Image()
    image.src='data:image/png;base64,'+encoded
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const context=canvas.getContext('2d')
    context.drawImage(image,0,0)
    const pixels=context.getImageData(0,0,image.width,image.height).data
    let lit=0
    for(let i=0;i<pixels.length;i+=4)if(Math.max(pixels[i],pixels[i+1],pixels[i+2])>12)lit++
    return lit
  },bytes.toString('base64'))
  assert.equal(nonBlack,0,'The hidden screen still shows combat')
  await shot(screen,'blackout')
  assert.ok(screenCalls.some(call=>call===('GET '+api+'/presentation/events')))
  assert.ok(screenCalls.every(call=>call.startsWith('GET '+api+'/') ||
    [origin+'/api/user/checkAuth',origin+'/api/sources'].some(path=>call==='GET '+path)),JSON.stringify(screenCalls))
  assert.deepEqual(errors,[])

  const reveal=render('/encounter',data=>data.currentUid==='p-'+second.id &&
    data.combatants.some(row=>row.health.current!=null))
  await json(await gm.request.put(presentation,{data:setup}))
  await reveal
  const masterApi=gm.request
  await Promise.all([gm.close(),player.close(),peer.close()])
  const retired=screen.waitForResponse(response=>response.url()===api+'/presentation' &&
    response.status()===404,{timeout:14000})
  assert.equal((await masterApi.delete(sessions+'/'+session.id)).status(),204)
  await retired
  await screen.waitForTimeout(700)
  await shot(screen,'retired-code')
  assert.equal((await screen.request.get(api+'/encounter')).status(),404)
  assert.deepEqual(errors,[])
  console.log('Verified joins, turn advance, hidden hit points, reload, blackout and retired display code')
} finally {
  console.log(requests.join('\n'),errors)
  await browser.close()
}
