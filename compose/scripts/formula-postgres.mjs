import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'
import {checkRichRoll} from './rich-roll-smoke.mjs'

const [origin,hero,kind]=process.argv.slice(2)
const edition={dnd:1,red:3,v20:2}[kind]
assert.ok(edition)
const note=kind!=='dnd'
const tab={dnd:'abilities',red:'personality',v20:'journal'}[kind]
const label=note?'Добыча':'Тайник · Добыча'
const {browser,requests,errors,actor,players,shot,tap,sessions}=await sessionFixture(origin,hero,'formula-'+kind)
try {
  const {master,uuid,room,owner,peer}=await players(false,edition)
  const page=owner.page, events=room+'/events'
  const pending=async()=>{
    const {keys}=await profileRecords(page)
    const hasBody=keys.some(key=>key.endsWith(':formula:'+hero))
    assert.equal(keys.some(key=>key.endsWith(':table-requests')),hasBody)
    return hasBody
  }
  const guide=await master.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:'+edition,device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  const live=master.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
  await master.goto(origin+'/sessions/'+uuid,{waitUntil:'domcontentloaded'})
  await live
  await master.waitForSelector('canvas')
  const open=async (label,link="")=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+hero+'?tab='+tab+link,{waitUntil:'domcontentloaded'})
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    if(kind==='red' && !await pending())await scrollNotes(page)
    await shot(page,label)
  }
  async function scrollNotes(target){
    await target.mouse.move(273,752)
    await target.mouse.wheel(0,3500)
    await target.waitForTimeout(1200)
  }
  // Sample the notification and close icon to the right of animated inline dice.
  const notification=target=>target.screenshot({clip:{x:226,y:839,width:143,height:50}})
  const tapNote=target=>tap(target,144,kind==='red'?850:201)
  if(note){
    await localOnly(peer.page,'visitor','')
    await localOnly(master,'master-sheet','&session='+uuid)
  }
  async function localOnly(viewer,role,link){
    const visitor=await viewer.context().newPage()
    const traffic=[]
    visitor.on('request',req=>{
      if(!['GET','HEAD'].includes(req.method())||req.url()===actor+'/sessions')traffic.push(req.method()+' '+req.url())
    })
    await visitor.goto(origin+'/char/'+hero+'?tab='+tab+link,{waitUntil:'domcontentloaded'})
    await visitor.waitForSelector('canvas')
    await visitor.waitForTimeout(2000)
    if(kind==='red')await scrollNotes(visitor)
    await shot(visitor,role)
    const region=()=>notification(visitor)
    const initial=await region()
    // Locate the fixture's d6. The read-only sheet omits empty biography rows.
    const die=await visitor.evaluate(async data=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,image.width,image.height).data
      let x=0,y=0,count=0
      for(let j=190;j<image.height;j++)for(let i=115;i<175;i++){
        const p=4*(j*image.width+i)
        if(pixels[p]>180 && pixels[p+1]>115 && pixels[p+2]<115){
          x+=i;y+=j;count++
        }
      }
      return count>40?{x:x/count,y:y/count}:null
    },(await visitor.screenshot()).toString('base64'))
    assert.ok(die,'Visible formula expected in '+role)
    if(!link)assert.ok(die.y<520,'Empty biography fields pushed the visitor note off screen')
    await tap(visitor,die.x,die.y)
    await shot(visitor,role+'-local')
    assert.ok(!initial.equals(await region()),'Expected a local roll for '+role)
    assert.deepEqual(traffic,[])
    const {keys}=await profileRecords(visitor)
    assert.ok(!keys.some(key=>key.endsWith(':formula:'+hero)||key.endsWith(':sheet:'+hero)))
    await visitor.close()
  }
  const packets=[]
  await page.route(events,async route=>{
    if(route.request().method()!=='POST')return route.continue()
    packets.push(route.request().postDataJSON())
    if(packets.length===3)return route.abort()
    const reply=await route.fetch()
    if(packets.length===1 && reply.ok())return route.abort()
    return route.fulfill({response:reply})
  })
  const roll=async label=>{
    const initial=packets.length
    if(note)await tapNote(page)
    else{
      await tap(page,313,319)
      await shot(page,label+'-options')
      await tap(page,145,402)
    }
    await tap(page,128,852)
    await shot(page,label+'-details')
    assert.equal(packets.length,initial,'No sharing without confirmation')
    await tap(page,140,531)
    await shot(page,label+'-lost')
    assert.ok(await pending(),'pending receipt')
  }
  await open('initial')
  const notice=()=>notification(page)
  const empty=await notice()
  async function waitNotice(label){
    // A replay can take longer than the tap animation. Wait for the actual
    // notification, then compare the settled result against the empty area.
    for(let i=0;i<32;i++){
      if(!empty.equals(await notice())) {
        await page.waitForTimeout(300)
        await shot(page,label)
        return notice()
      }
      await page.waitForTimeout(125)
    }
    await shot(page,label+'-timeout')
    assert.fail(label+' notification did not appear')
  }
  const panel=viewer=>viewer.screenshot({clip:{x:45,y:824,width:278,height:52}})
  await shot(master,'master-ready')
  const baseline=await panel(master), other=await panel(peer.page)
  await roll('first')
  assert.equal(packets.length,1)
  checkRichRoll(packets[0],hero,label)
  const verify=async viewer=>{
    const rows=(await json(await viewer.request.get(events))).events.filter(e=>e.type==='dice_roll')
    assert.equal(rows.length,1)
    assert.equal(rows[0].clientActionId,packets[0].clientActionId)
    assert.deepEqual(rows[0].data.result,packets[0].data.result)
  }
  await verify(master)
  for(let n=0;n<16 && baseline.equals(await panel(master));n++)await master.waitForTimeout(150)
  await shot(master,'master-result')
  assert.ok(!baseline.equals(await panel(master)),'master receives a live notification')
  assert.ok(other.equals(await panel(peer.page)),'no notification for the other player')
  await open('retry')
  const acknowledged=page.waitForResponse(r=>r.url()===events&&r.request().method()==='POST',{timeout:10000})
  await tap(page,135,note?158:242)
  assert.ok((await acknowledged).ok())
  const confirmation=await waitNotice('confirmed')
  assert.ok(!empty.equals(confirmation),'successful replay should be visible')
  assert.deepEqual(packets,[packets[0],packets[0]])
  assert.ok(!await pending())
  await verify(master)
  // sessionEventReadAccess reserves dice history for the master.
  for(const viewer of [peer.page,page]){
    const history=await json(await viewer.request.get(events))
    assert.ok(!history.events.some(e=>e.type==='dice_roll'))
  }
  await open('second')
  await roll('second')
  checkRichRoll(packets[2],hero,label)
  assert.notEqual(packets[2].clientActionId,packets[0].clientActionId)
  const {chars}=await json(await page.request.get(origin+'/api/chars'))
  const id=chars.find(c=>c.uuid===hero).id
  // Let the live stream verify the revocation before navigation can cancel its GET.
  const revoked=page.waitForResponse(r=>r.url()===room && r.request().method()==='GET' && r.status()===403,{timeout:15000})
  assert.ok((await master.request.delete(room+'/participants/'+id)).ok())
  await revoked
  await open('revoked')
  assert.ok(await pending())
  const denied=page.waitForResponse(r=>r.url()===events&&r.request().method()==='POST',{timeout:5000})
  await tap(page,135,note?158:242)
  assert.equal((await denied).status(),403)
  const rejection=await waitNotice('denied')
  assert.ok(!empty.equals(rejection) && !confirmation.equals(rejection),'show rejection after panel closes')
  assert.deepEqual(packets[3],packets[2])
  assert.ok(!await pending())
  // A stale link must not subscribe to the new party, even when it is the only one available.
  await page.goto('about:blank')
  const {uuid:next}=await json(await master.request.post(sessions,{data:{name:'Другой стол',systemId:edition,sourceVersionId:edition}}))
  const nextRoom=sessions+'/'+next
  const joined=await page.request.post(nextRoom+'/join',{data:{charId:id,replaceExisting:false}})
  assert.equal(joined.status(),204)
  const traffic=[]
  page.on('request',request=>{
    const url=request.url()
    if(url.startsWith(nextRoom)||url.startsWith(actor+'/interactions')||url.startsWith(actor+'/item-transfers')) traffic.push(url)
  })
  await open('expired','&session='+uuid)
  const menu=()=>page.screenshot({clip:{x:52,y:78,width:264,height:180}})
  const closed=await menu()
  await tap(page,318,34)
  assert.ok(!closed.equals(await menu()),'party chooser opened')
  await shot(page,'choose-party')
  assert.deepEqual(traffic,[])
  assert.deepEqual((await json(await master.request.get(nextRoom+'/events'))).events,[])
  const connected=page.waitForResponse(r=>r.url().startsWith(nextRoom+'/live')&&r.ok(),{timeout:20000})
  await open('recovered')
  await connected
  assert.equal(packets.length,4)
  assert.ok(!await pending())
  assert.ok(empty.equals(await notice()),'a resolved command must not reopen')
  assert.ok((await json(await page.request.get(origin+'/api/chars'))).chars.some(c=>c.uuid===hero))
  await verify(master)
  assert.deepEqual(errors,['owner 403 /api/sessions/'+uuid,'owner 403 /api/sessions/'+uuid+'/events'])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
