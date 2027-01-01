import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'
import {returnBeforeFrame} from './foreground-return.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,newContext,errors,login,sessions,shot,tap}=await sessionFixture(origin,hero,'display-controls')
try {
  const gm=await login('guest')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Обсерватория',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid,library=room+'/materials',settings=room+'/presentation'
  const note=await json(await gm.request.post(library,{data:{
    kind:'note',name:'Записка',content:'Северный вход откроется после заката.',noteStyle:'letter',relations:[],
  }}))
  const defaults={mode:'material',visible:true,materialId:note.id,showHealth:false,healthDisplay:'words',
    showGraveyard:false,displayScale:100,effect:'none',transition:'cut',broadcastMusic:false}
  const installed=await json(await gm.request.put(settings,{data:{...defaults,expectedRevision:0,expectedMaterialVersion:note.editVersion}}))
  assert.equal((await gm.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})).status(),204)

  const panel=await gm.context().newPage()
  panel.on('pageerror',err=>errors.push(err.message))
  const screen=await (await newContext()).newPage()
  await screen.setViewportSize({width:980,height:660})
  const publicApi=origin+'/api/public/sessions/'+installed.displayCode+'/presentation'
  async function visit(page,url){
    await page.goto(origin+url)
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1400)
  }
  const connected=screen.waitForResponse(response=>response.url()===publicApi+'/events'&&response.ok(),{timeout:18000})
  async function holdAuth(page) {
    const fetched=Promise.withResolvers(),release=Promise.withResolvers()
    await page.route(origin+'/api/user/checkAuth',async route=>{
      try {
        const response=await route.fetch()
        fetched.resolve(await json(response))
        await release.promise
        await route.fulfill({response})
      } catch(error) {
        fetched.reject(error)
      }
    },{times:1})
    return {fetched:fetched.promise,release:release.resolve}
  }
  const [libraryAuth,panelAuth]=await Promise.all([holdAuth(gm),holdAuth(panel)])
  const privateReads=[]
  for(const page of [gm,panel])page.on('request',req=>{
    if(req.url()===room)privateReads.push(page)
  })
  const reached=page=>page.waitForResponse(r=>r.url()===room && r.ok(),{timeout:10000})
  const visiting=Promise.all([
    visit(gm,'/sessions/'+uuid+'?view=materials&material='+note.id),
    visit(panel,'/sessions/'+uuid+'?view=combat'),
    visit(screen,'/screen/'+installed.displayCode),
  ])
  const identities=await Promise.all([libraryAuth.fetched,panelAuth.fetched])
  assert.ok(identities.every(identity=>identity.auth && identity.user.id===identities[0].user.id))
  assert.deepEqual(privateReads,[],'A cold tab used private data before its identity was confirmed')
  const libraryReady=reached(gm)
  libraryAuth.release()
  await libraryReady
  const panelReady=reached(panel)
  const encounterReady=panel.waitForResponse(r=>r.url()===room+'/encounter' && r.ok(),{timeout:10000})
  panelAuth.release()
  try {
    await Promise.all([panelReady, encounterReady])
  } catch(error) {
    await shot(panel,'panel-cold-start-failed')
    throw error
  }
  await visiting
  await connected
  await panel.bringToFront()
  await panel.evaluate(()=>new Promise(ready=>requestAnimationFrame(()=>requestAnimationFrame(ready))))
  const displayReady=panel.waitForResponse(r=>r.url()===settings && r.request().method()==='GET' && r.ok(),{timeout:10000})
  await tap(panel,29,89)
  await displayReady
  await panel.waitForTimeout(950)
  await shot(gm,'library-showing')
  await shot(panel,'panel-showing')
  await shot(screen,'public-letter')
  const connections=await json(await gm.request.get(room+'/presentation-connections'))
  assert.equal(connections.connectedScreens,1,'The master tabs counted as audience screens')
  for(const width of [834,1440]) {
    await Promise.all([panel.setViewportSize({width,height:915}),gm.setViewportSize({width,height:915})])
    await panel.waitForTimeout(500)
    await shot(panel,'panel-'+width)
    await shot(gm,'library-'+width)
  }
  await Promise.all([panel.setViewportSize({width:390,height:915}),gm.setViewportSize({width:390,height:915})])
  await panel.waitForTimeout(650)
  const readScreen=async()=>json(await gm.request.get(settings))
  const getScreen=(page,predicate)=>page.waitForResponse(async response=>response.url()===settings &&
    response.request().method()==='GET' && response.ok() && predicate(await response.json().catch(()=>({}))),{timeout:22000})
  const getPublic=predicate=>screen.waitForResponse(async response=>response.url()===publicApi &&
    response.ok() && predicate(await response.json().catch(()=>({}))),{timeout:14000})
  const write=(page,status=200)=>page.waitForResponse(response=>response.url()===settings &&
    response.request().method()==='PUT' && response.status()===status,{timeout:14000})
  const form=response=>response.request().postDataJSON()
  const observed=[]
  for(const [name,page] of [['panel',panel],['library',gm],['public',screen]])page.on('response',async response=>{
    if(response.url()!==(name==='public'?publicApi:settings))return
    const state=await response.json().catch(()=>({}))
    observed.push([name,response.request().method(),response.status(),state.visible,state.materialId,state.revision])
  })
  async function focus(page) {
    await page.bringToFront()
    await page.evaluate(()=>{
      for(const value of ['hidden','visible']){
        Object.defineProperty(document,'visibilityState',{configurable:true,value})
        document.dispatchEvent(new Event('visibilitychange'))
      }
      delete document.visibilityState
    })
  }
  const posted=[]
  panel.on('request',req=>{
    if(req.url()===settings&&req.method()==='PUT')posted.push(req.postDataJSON())
  })

  await shot(panel,'panel-phone')
  await tap(panel,329,785)
  const hidden=write(panel)
  const libraryHidden=getScreen(gm,state=>!state.visible && state.materialId===note.id).catch(error=>error)
  await tap(panel,90,429)
  await shot(panel,'panel-blackout-requested')
  const hide=form(await hidden)
  assert.equal(hide.displayScale,100,'Blackout wrote the appearance draft')
  assert.equal(hide.materialId,note.id)
  assert.equal(hide.expectedRevision,installed.revision)
  assert.equal(hide.visible,false)
  const publicHidden=getPublic(state=>!state.visible && state.material==null)
  await screen.bringToFront()
  await returnBeforeFrame(screen)
  await publicHidden
  await focus(gm)
  const result=await libraryHidden
  if(result instanceof Error){
    await shot(gm,'library-not-updated')
    const {mode,visible,materialId,revision}=await readScreen()
    console.log(JSON.stringify({observed,screen:{mode,visible,materialId,revision},visibility:await gm.evaluate(()=>document.visibilityState)}))
    throw result
  }
  await shot(panel,'panel-draft-retained')
  await shot(gm,'library-hidden')
  await shot(screen,'public-hidden')

  const resumed=write(gm)
  const panelResumed=getScreen(panel,state=>state.visible && state.revision>hide.expectedRevision+1)
  await tap(gm,169,668)
  const reveal=form(await resumed)
  assert.equal(reveal.expectedMaterialVersion,note.editVersion)
  assert.equal(reveal.visible,true)
  assert.equal(reveal.displayScale,100)
  await focus(panel)
  await panelResumed
  await shot(gm,'library-resumed')
  async function scrollPanel(dy){
    await panel.mouse.move(370,831)
    await panel.mouse.wheel(0,dy)
    await panel.waitForTimeout(600)
  }
  await scrollPanel(760)
  await shot(panel,'panel-draft-actions')
  const applied=write(panel)
  await tap(panel,62,827)
  assert.equal(form(await applied).displayScale,101,'The pending increment was discarded')
  await scrollPanel(-860)
  await tap(panel,329,785)
  const before=await readScreen()
  let raced=false
  const race=async route=>{
    if(route.request().method()==='PUT' && !raced) {
      raced=true
      await json(await gm.request.put(settings,{data:{...defaults,expectedRevision:before.revision,
        expectedMaterialVersion:note.editVersion,displayScale:108,effect:'snow'}}))
    }
    await route.continue()
  }
  await panel.route(settings,race)
  const rejected=write(panel,409)
  await tap(panel,84,430)
  await rejected
  await panel.unroute(settings,race)
  assert.ok(raced)
  const winner=await readScreen()
  assert.equal(winner.displayScale,108)
  assert.equal(winner.effect,'snow')
  assert.equal(winner.visible,true,'A stale blackout changed the display')
  await scrollPanel(760)
  await shot(panel,'panel-conflict')
  const attempts=posted.length
  await tap(panel,62,824)
  assert.equal(posted.length,attempts,'A conflicting draft was published')
  await tap(panel,223,826)
  const reviewed=write(panel)
  await tap(panel,62,826)
  const appliedReview=form(await reviewed)
  assert.equal(appliedReview.expectedRevision,winner.revision)
  assert.equal(appliedReview.displayScale,102)
  assert.equal(appliedReview.effect,'snow')
  const latest=await readScreen()

  await gm.bringToFront()
  await returnBeforeFrame(gm)
  await gm.waitForTimeout(1400)
  const cleared=getPublic(state=>state.visible && state.mode==='idle' && state.material==null).catch(error=>error)
  const removed=write(gm)
  await tap(gm,171,719)
  await shot(gm,'library-remove-requested')
  const clear=form(await removed)
  await focus(screen)
  assert.equal(clear.expectedRevision,latest.revision)
  assert.equal(clear.mode,'idle')
  assert.equal(clear.materialId,null)
  assert.equal(clear.displayScale,102)
  const clearedResult=await cleared
  if(clearedResult instanceof Error) {
    await shot(screen,'public-clear-missed')
    const {mode,visible,materialId,revision}=await readScreen()
    console.log(JSON.stringify({observed,screen:{mode,visible,materialId,revision},
      visibility:await screen.evaluate(()=>document.visibilityState)}))
    throw clearedResult
  }
  await screen.waitForTimeout(650)
  assert.ok((await json(await gm.request.get(library))).materials.some(row=>row.id===note.id))
  await shot(gm,'library-material-kept')
  await shot(screen,'public-cleared')
  assert.deepEqual(errors,[])
  console.log('Verified master commands from both surfaces, isolated appearance draft and rejected stale blackout')
} finally {
  await browser.close()
}
