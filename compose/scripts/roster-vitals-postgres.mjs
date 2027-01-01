import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,newContext,errors,requests,actor,sessions,login,shot,tap}=await sessionFixture(origin,hero,'roster-vitals')
try {
  const gm=await login('guest'),owner=await login('owner'),peer=await login('peer')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid,board=room+'/encounter',present=room+'/presentation'
  const live=room+'/live'
  // Cut the actual EventSource once. Browser offline emulation can keep an already
  // open SSE request alive. All subsequent requests still go to the real Go API.
  await gm.addInitScript(endpoint=>{
    const NativeSource=window.EventSource
    window.EventSource=class extends NativeSource {
      constructor(url,options) {
        super(url,options)
        if(this.url.startsWith(endpoint))window.cutRosterStream=()=>{
          if(this.readyState!==NativeSource.OPEN)return false
          this.dispatchEvent(new Event('error'))
          return this.readyState===NativeSource.CLOSED
        }
      }
    }
  },live)
  async function join(page,expected) {
    const {chars}=await json(await page.request.get(origin+'/api/chars'))
    const player=expected?chars.find(row=>row.uuid===expected):chars[0]
    assert.ok(player)
    assert.equal((await page.request.post(room+'/join',{data:{charId:player.id}})).status(),204)
    return player
  }
  const player=await join(owner,hero)
  await join(peer)
  const uid='p-'+player.id
  const setting=async value=>assert.equal((await gm.request.patch(room+'/settings',{data:{key:'players.seeHp',value}})).status(),204)
  await setting(true)
  const {version}=await json(await gm.request.get(board))
  const patch=(path,value)=>({op:'set',path,value})
  await json(await gm.request.patch(board,{data:{baseVersion:version,mutationId:randomUUID(),patches:[
    patch(['combatants'],[{uid,type:'player',charId:player.id,position:'combat',initiative:18}]),
    patch(['active'],true),patch(['round'],1),patch(['turnIndex'],0),
  ]}}))
  const setup={mode:'combat',visible:true,showHealth:true,healthDisplay:'numbers',showGraveyard:false,
    displayScale:100,effect:'none',transition:'cut',broadcastMusic:false}
  const {displayCode}=await json(await gm.request.put(present,{data:setup}))
  const context=await newContext()
  const screen=await context.newPage()
  const publicEncounter=origin+'/api/public/sessions/'+displayCode+'/encounter'
  screen.on('pageerror',err=>errors.push(err.message))
  await screen.setViewportSize({width:980,height:660})
  const publicRow=data=>data.combatants?.find(row=>row.uid===uid)
  async function open(page,path,flow) {
    if(flow) assert.equal((await page.request.put(origin+'/api/account/tutorials',{data:{
      flowId:flow,sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})).status(),204)
    const stream=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:22000})
    await page.goto(origin+path,{waitUntil:'domcontentloaded'})
    await stream
    await page.waitForSelector('canvas')
  }
  const publicRead=predicate=>screen.waitForResponse(async r=>r.url()===publicEncounter && r.ok() &&
    predicate(publicRow(await r.json().catch(()=>({})))),{timeout:18000})
  const first=publicRead(row=>row?.health.current===21 && row.health.maximum===29 && row.states.length===0)
  await Promise.all([
    open(gm,'/sessions/'+uuid+'?view=combat','session-dm'),
    open(owner,'/char/'+hero),
    open(peer,'/sessions/'+uuid,'session-player'),
    screen.goto(origin+'/screen/'+displayCode),
  ])
  await first
  await gm.waitForTimeout(1400)
  await tap(gm,112,32)
  await gm.waitForTimeout(1400)
  await shot(gm,'party-initial')
  await shot(owner,'sheet-initial')
  await shot(peer,'peer-shared')
  await shot(screen,'screen-initial')
  const member=async(page)=>(await json(await page.request.get(room))).participants.find(row=>row.charUuid===hero)
  const patchSheet=async (page,...patches)=>{
    const current=await member(gm)
    const reply=await json(await page.request.patch(actor+'/data',{data:{
      baseVersion:current.version,mutationId:randomUUID(),patches,metadata:[{}],
    }}))
    assert.equal(reply.version,current.version+1)
    return reply
  }
  async function dangerInk(page,clip) {
    return page.evaluate(async png=>{
      const image=new Image()
      image.src='data:image/png;base64,'+png
      await image.decode()
      const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
      canvas.width=image.width
      canvas.height=image.height
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,canvas.width,canvas.height).data
      let red=0
      for(let i=0;i<pixels.length;i+=4)if(pixels[i]>150 && pixels[i]-pixels[i+1]>55 &&
        pixels[i]-pixels[i+2]>35)red++
      return red
    },(await page.screenshot({clip})).toString('base64'))
  }
  const hpClip={x:111,y:27,width:165,height:49}
  const ownerHP=()=>owner.screenshot({clip:hpClip})
  const beforeHP=await ownerHP()
  const ownerRefresh=owner.waitForResponse(async r=>r.url()===actor && r.ok() &&
    (await r.json().catch(()=>({}))).data?.values?.hp?.current===7,{timeout:16000})
  const injury=publicRead(row=>row?.health.current===7 && row.health.maximum===29 && row.health.kind==='critical')
  await patchSheet(gm,patch(['values','hp','current'],7),patch(['values','hp','temp'],0))
  await Promise.all([injury,ownerRefresh])
  await owner.waitForTimeout(800)
  assert.ok(!beforeHP.equals(await ownerHP()),'Owner still sees health from before the master edit')
  await shot(owner,'sheet-injured')
  await shot(gm,'party-injured')
  await shot(screen,'screen-injured')

  const state=(uid,label,kind,value)=>({uid,effect_id:801,params:{level:2},duration:{kind,value},
    concentration:true,source:{label}})
  const sources=[state('spell-cold','Тайное имя','rounds',2),state('trap-cold','Секрет ловушки','minutes',3)]
  const add=publicRead(row=>row?.states.some(item=>item.name==='Ледяная скованность'))
  const firstBadge={x:30,y:806,width:220,height:55}
  const secondBadge={...firstBadge,y:868,height:47}
  assert.equal(await dangerInk(gm,firstBadge),0)
  await patchSheet(owner,patch(['values','states'],sources))
  const projected=publicRow(await (await add).json())
  assert.equal(projected.states.length,1)
  assert.ok(!JSON.stringify(projected).includes('Секрет'))
  assert.ok(!JSON.stringify(projected).includes('Тайное имя'))
  const peerVisible=(await member(peer)).data.values
  assert.deepEqual(peerVisible.hp,{current:7,temp:0,max:{base:24,bonuses:[{value:5}]}})
  assert.equal(peerVisible.states,undefined)
  assert.equal(peerVisible.notes,undefined)
  await gm.waitForTimeout(1300)
  assert.ok(await dangerInk(gm,firstBadge)>100,'The first effect badge did not appear')
  assert.ok(await dangerInk(gm,secondBadge)>100,'The second effect badge did not appear')
  await shot(gm,'party-effects')
  await shot(screen,'screen-deduplicated')

  const disconnected=gm.waitForEvent('requestfailed',{predicate:r=>r.url().startsWith(live),timeout:16000})
  const liveRoute=url=>url.href.startsWith(live)
  const forceOffline=route=>route.abort('failed')
  await gm.route(liveRoute,forceOffline)
  assert.ok(await gm.evaluate(()=>window.cutRosterStream?.()))
  // Reconnect only the master page. The owner and public screen stay open.
  const surviving=publicRead(row=>row?.states.length===1 && row.health.current===0)
  await patchSheet(owner,patch(['values','states'],[sources[1]]),patch(['values','hp','current'],0),
    patch(['values','hp','ds_success'],1),patch(['values','hp','ds_failure'],2))
  const down=publicRow(await (await surviving).json())
  assert.equal(down.health.kind,'down')
  assert.ok(!('ds_success' in down.health))
  assert.ok((await disconnected).url().startsWith(live))
  const reconnected=gm.waitForResponse(r=>r.url().startsWith(live)&&r.ok(),{timeout:17000})
  await gm.unroute(liveRoute,forceOffline)
  await reconnected
  assert.equal((await member(gm)).data.values.states.length,1)
  await gm.waitForTimeout(3700)
  assert.equal(await dangerInk(gm,{...firstBadge,height:34}),0,'An old effect remained after reconnecting')
  assert.ok(await dangerInk(gm,{...firstBadge,y:846})>100,'The remaining effect is absent')
  await shot(gm,'party-recovered')
  await shot(peer,'peer-down')
  await shot(screen,'screen-down')
  assert.ok(await dangerInk(peer,{x:305,y:438,width:60,height:32})>30,'Peer cannot see allowed health')
  assert.equal(await dangerInk(peer,{x:220,y:438,width:85,height:32}),0,'Peer sees private death saves')
  assert.ok(!requests.some(r=>r.startsWith('guest ') && r.endsWith('/api/char/'+hero)),'Roster opened the private sheet')
  for(const width of [834,1440]) {
    await gm.setViewportSize({width,height:915})
    await gm.waitForTimeout(500)
    await shot(gm,'party-'+width)
  }
  await gm.setViewportSize({width:390,height:915})
  await gm.waitForTimeout(550)
  const workspace=gm.url(),endpoint=actor+'/data'
  async function openEffect() {
    const opened=gm.waitForResponse(r=>r.url()===actor && r.ok(),{timeout:14000})
    await tap(gm,100,877)
    await opened
    await gm.waitForTimeout(850)
    assert.equal(gm.url(),workspace,'Effect editor replaced the master workspace')
  }
  async function closeEffect() {
    await gm.keyboard.press('Escape')
    await gm.waitForTimeout(550)
  }
  await openEffect()
  await shot(gm,'effect-editor')
  await tap(gm,342,625)
  await tap(gm,100,753)
  await gm.keyboard.press('Control+KeyA')
  await gm.keyboard.insertText('7')
  await gm.waitForTimeout(300)
  const packets=[]
  const loseReceipt=async route=>{
    packets.push(route.request().postData())
    if(packets.length!==1)return route.continue()
    const committed=await route.fetch()
    assert.ok(committed.ok(),await committed.text())
    await route.abort()
  }
  await gm.route(endpoint,loseReceipt)
  const lost=gm.waitForEvent('requestfailed',{predicate:r=>r.url()===endpoint && r.method()==='PATCH',timeout:12000})
  const ownerUpdate=owner.waitForResponse(async r=>r.url()===actor && r.ok() &&
    (await r.json().catch(()=>({}))).data?.values?.states?.[0]?.duration?.value===7,{timeout:16000})
  await tap(gm,323,882)
  await Promise.all([lost,ownerUpdate])
  await shot(gm,'effect-receipt-lost')
  const retry=gm.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH' && r.ok(),{timeout:12000})
  await tap(gm,285,884)
  await retry
  await gm.unroute(endpoint,loseReceipt)
  assert.equal(packets.length,2)
  assert.equal(packets[0],packets[1],'Retry changed the command after the reply was lost')
  const sent=JSON.parse(packets[0])
  assert.deepEqual(sent.patches[0].path,['values','states',{id:'trap-cold',idField:'uid'}])
  const edited=(await member(gm)).data.values.states[0]
  assert.equal(edited.params.level,3)
  assert.equal(edited.duration.value,7)
  assert.equal(edited.concentration,true)
  assert.deepEqual(edited.source,sources[1].source)
  assert.equal((await member(gm)).version,sent.baseVersion+1)
  await gm.waitForTimeout(1100)
  await shot(gm,'effect-saved')

  const sibling=state('other-cold','Второй источник','rounds',5)
  await patchSheet(owner,patch(['values','states'],[edited,sibling]))
  await gm.waitForTimeout(1000)
  await openEffect()
  await tap(gm,342,625)
  const otherEdit={...edited,params:{level:6}}
  const changeBeforeDelivery=async route=>{
    await patchSheet(owner,patch(['values','states'],[otherEdit,sibling]))
    await route.continue()
  }
  await gm.route(endpoint,changeBeforeDelivery,{times:1})
  const clash=gm.waitForResponse(r=>r.url()===endpoint && r.status()===409,{timeout:14000})
  await tap(gm,324,883)
  await clash
  await gm.waitForTimeout(950)
  assert.deepEqual((await member(gm)).data.values.states,[otherEdit,sibling])
  await shot(gm,'effect-conflict')
  await closeEffect()

  await openEffect()
  await tap(gm,75,815)
  const removed=gm.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH' && r.ok(),{timeout:12000})
  await tap(gm,312,884)
  const removal=await removed
  assert.equal(removal.request().postDataJSON().patches[0].op,'remove')
  assert.deepEqual((await member(gm)).data.values.states,[sibling])
  await gm.waitForTimeout(950)
  await shot(gm,'effect-removed')

  const hidden=publicRead(row=>row?.states.length===1 && row.health.current==null)
  await json(await gm.request.put(present,{data:{...setup,showHealth:false}}))
  await hidden
  await setting(false)
  const redacted=(await member(peer)).data.values
  assert.equal(redacted.hp,undefined)
  assert.equal(redacted.states,undefined)
  await peer.waitForTimeout(800)
  await shot(peer,'peer-redacted')
  await shot(screen,'screen-redacted')
  assert.equal(await dangerInk(peer,{x:305,y:438,width:60,height:32}),0,'Peer retained health after being denied')

  await openEffect()
  await tap(gm,342,625)
  const writes=()=>requests.filter(line=>line.startsWith('guest ') && line.includes(' PATCH /api/char/')).length
  const beforeRevoke=writes()
  assert.equal((await owner.request.delete(room+'/leave')).status(),204)
  await gm.waitForTimeout(1100)
  assert.ok(!(await json(await gm.request.get(room))).participants.some(row=>row.charUuid===hero))
  await shot(gm,'effect-revoked')
  await tap(gm,323,883)
  assert.equal(writes(),beforeRevoke,'A revoked editor still submitted its draft')
  const remaining=await json(await owner.request.get(actor))
  assert.deepEqual(remaining.data.values.states,[sibling])
  assert.equal(errors.filter(line=>line==='guest 409 /api/char/'+hero+'/data').length,1)
  assert.deepEqual(errors.filter(line=>line!=='guest 409 /api/char/'+hero+'/data' &&
    line!=='owner 403 /api/sessions/'+uuid),[])
  console.log('Verified master-to-sheet HP, party effects, public de-duplication, independent effects, editing and duplicate receipt, conflict, revocation and player visibility')
} finally {
  await browser.close()
}
