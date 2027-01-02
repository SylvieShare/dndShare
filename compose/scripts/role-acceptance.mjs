import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {mkdirSync,writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {chromium,firefox,webkit} from 'playwright'
import {waitForOrigin} from './offline-origin-edit.mjs'
import {waitForPrimaryAction} from './canvas-actions.mjs'

const [origin,reportDirectory,releaseCommit]=process.argv.slice(2)
const loopback=/^http:\/\/127\.0\.0\.1:\d+$/.test(origin)
assert.ok(loopback||['https://new.dndshare.ru','https://dndshare.ru'].includes(origin),'Unknown acceptance origin')
const output=loopback?join(process.env.DND_COMPOSE_OUTPUT,'role-acceptance'):reportDirectory
const expectedCommit=loopback?null:releaseCommit
assert.ok(output,'Choose a report directory')
if(!loopback)assert.match(expectedCommit,/^[a-f0-9]{40}$/)

mkdirSync(output,{recursive:true})
const engines={chromium,firefox,webkit}
const engine=process.env.DND_TEST_ENGINE||'chromium'
assert.ok(Object.hasOwn(engines,engine),'Expected chromium, firefox or webkit')
const browser=await engines[engine].launch(engine==='chromium'?{executablePath:process.env.DND_TEST_CHROMIUM||undefined}:{})
const report={origin,engine,browser:browser.version(),checks:[]}
const cleanup=[]
const writes=new Set()
const errors=[]
const pages=[]
const suffix=randomUUID().slice(0,8)
const label='Проверка перехода '+suffix

async function request(context,method,path,{data,status=200}={}){
  const response=await context.request.fetch(origin+path,{method,data,maxRedirects:0,timeout:15000})
  try{
    assert.equal(response.status(),status,method+' '+path)
    if(status===200)return await response.json()
  }finally{await response.dispose()}
}
const get=(context,path,status)=>request(context,'GET',path,{status})
const post=(context,path,data,status)=>request(context,'POST',path,{data,status})
const remove=(context,path)=>request(context,'DELETE',path,{status:204})
const patch=(path,value)=>({op:'set',path,value})
const picture=(page,name)=>page.screenshot({path:join(output,name+'.png')})

async function mapFrame(page,name,{green=false,blue=false,dark=false}={}){
  const deadline=Date.now()+10000
  do {
    const png=await page.screenshot()
    const frame=await page.evaluate(async encoded=>{
      const image=new Image()
      image.src='data:image/png;base64,'+encoded
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const context=canvas.getContext('2d')
      context.drawImage(image,0,0)
      const pixels=context.getImageData(0,0,image.width,image.height).data
      let green=0,blue=0,lit=0
      for(let offset=0;offset<pixels.length;offset+=4){
        const r=pixels[offset],g=pixels[offset+1],b=pixels[offset+2]
        if(r===72&&g===221&&b===135)green++
        if(r===72&&g===136&&b===255)blue++
        if(Math.max(r,g,b)>12)lit++
      }
      return {green,blue,lit}
    },png.toString('base64'))
    if((green?frame.green>350:frame.green===0)&&(blue?frame.blue>350:frame.blue===0)&&
      (!dark||frame.lit===0)){
      writeFileSync(join(output,name+'.png'),png)
      return
    }
    await page.waitForTimeout(100)
  }while(Date.now()<deadline)
  assert.fail('Unexpected rendered map frame: '+name)
}

async function profile(role){
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers:'block'})
  await context.route('**/*',route=>{
    const request=route.request()
    const url=new URL(request.url())
    if(url.origin===origin){
      if(['GET','HEAD'].includes(request.method())||writes.has(request.method()+' '+url.pathname))
        return route.continue()
      errors.push('Unexpected request '+request.method()+' '+url.pathname)
    }else if(request.method()==='GET'&&url.origin==='https://storage.yandexcloud.net'&&
      url.pathname.startsWith('/dndshare/system-item-media/v1/')&&!url.search){
      return route.continue()
    }
    return route.abort('blockedbyclient')
  })
  if(role==='viewer')return context
  const login=process.env['DND_ACCEPTANCE_'+role+'_LOGIN']
  const password=process.env['DND_ACCEPTANCE_'+role+'_PASSWORD']
  assert.ok(login&&password,'Missing dedicated '+role.toLowerCase()+' acceptance profile')
  if(!loopback)assert.match(login,/^dndshare-qa-[a-z0-9-]+$/,'Use a dedicated acceptance account')
  const reply=await post(context,'/api/user/auth',{login,password})
  assert.ok(reply.auth&&reply.user?.id,'Authentication failed for '+role.toLowerCase())
  assert.deepEqual(reply.user.roles,[],'Acceptance uses ordinary player accounts')
  cleanup.push(()=>post(context,'/api/user/logout',undefined))
  return context
}

async function pageFor(context){
  const page=await context.newPage()
  page.on('pageerror',error=>errors.push(error.message))
  pages.push(page)
  return page
}

async function render(page,path){
  await page.goto(origin+path,{waitUntil:'domcontentloaded',timeout:45000})
  await page.locator('#dnd-root canvas').first().waitFor({state:'visible',timeout:45000})
  await page.locator('#dnd-loading').waitFor({state:'detached',timeout:45000})
  const prefix=await page.evaluate(()=>new URL(document.baseURI).pathname)
  assert.match(prefix,/^\/static\/compose-[a-f0-9]{24}\/$/)
  if(report.prefix)assert.equal(prefix,report.prefix)
  else report.prefix=prefix
}

function response(page,path,match=()=>true){
  return page.waitForResponse(async event=>event.url()===origin+path&&event.ok()&&
    match(await event.json().catch(()=>({}))),{timeout:26000})
}

async function newCharacter(context,templateId,sourceVersionId,name){
  const {uuid,charId}=await request(context,'PUT','/api/chars/creation/'+randomUUID(),{data:{
    templateId,sourceVersionId,data:{
      var:{stats:{"1":0,"2":0,"3":0,"4":0,"5":0,"6":0}},
      values:{name,hp:{current:21,max:29},person_origin:'Причал'},
    },
  }})
  assert.match(uuid,/^[0-9a-f-]{36}$/)
  assert.ok(Number.isSafeInteger(charId)&&charId>0)
  cleanup.push(()=>remove(context,'/api/char/'+uuid))
  await request(context,'PUT','/api/char/'+uuid+'/public',{data:{publicVisible:false},status:204})
  return {uuid,charId}
}

async function saveOrigin(page,actor,text){
  writes.add('PATCH '+actor+'/data')
  await waitForOrigin(page)
  await page.mouse.click(92,290,{delay:60})
  await page.waitForTimeout(520)
  await page.mouse.click(90,807,{delay:60})
  await page.waitForTimeout(400)
  await page.keyboard.press('Control+KeyA')
  await page.keyboard.insertText(text)
  await waitForPrimaryAction(page,315,886)
  const [saved]=await Promise.all([
    page.waitForResponse(r=>r.url()===origin+actor+'/data'&&r.request().method()==='PATCH'&&r.ok(),{timeout:12000}),
    page.mouse.click(315,886),
  ])
  return saved.json()
}

async function battle(player,master,viewer,room,code,playerId){
  const encounter=room+'/encounter'
  async function change(...patches){
    const {version}=await get(master,encounter)
    return request(master,'PATCH',encounter,{data:{baseVersion:version,mutationId:randomUUID(),patches}})
  }
  const first='p-'+playerId, second='qa-sentry'
  await change(patch(['combatants'],[
    {uid:first,type:'player',charId:playerId,position:'combat',initiative:18},
    {uid:second,type:'npc',position:'combat',initiative:12,hpCurrent:12,override:{name:'Страж',hp:12}},
  ]),patch(['active'],true),patch(['round'],1),patch(['turnIndex'],0))
  assert.ok(await request(master,'PUT',room+'/presentation',{data:{
    mode:'combat',visible:true,showHealth:false,healthDisplay:'words',showGraveyard:false,displayScale:100,
    effect:'none',transition:'cut',broadcastMusic:false,
  }}))
  const queuePath='/api/public/sessions/'+code+'/encounter'
  const address='/screen/'+code
  const screen=await pageFor(player)
  await screen.addInitScript((eventsPath)=>{
    const NativeSource=window.EventSource
    window.EventSource=class extends NativeSource{
      constructor(url,options){
        super(url,options)
        if(new URL(this.url).pathname===eventsPath){
          window.acceptanceDisplayStream=()=>{
            if(this.readyState===NativeSource.OPEN)this.dispatchEvent(new Event('error'))
          }
        }
      }
    }
  },'/api/public/sessions/'+code+'/presentation/events')
  const [opening]=await Promise.all([response(screen,queuePath,data=>data.currentUid===first),render(screen,address)])
  assert.equal((await opening.json()).combatants.length,2)
  await screen.waitForFunction(()=>typeof window.acceptanceDisplayStream==='function')
  await picture(screen,'first-turn')
  await player.setOffline(true)
  try{
    // Chromium can keep an already-open EventSource alive during offline emulation.
    await screen.evaluate(()=>window.acceptanceDisplayStream())
    const result=await change(patch(['turnIndex'],1))
    assert.ok(result.version)
    assert.equal((await get(viewer,queuePath)).currentUid,second)
    await Promise.all([response(screen,queuePath,data=>data.currentUid===second),player.setOffline(false)])
  }finally{await player.setOffline(false)}
  assert.equal((await get(master,encounter)).data.turnIndex,1)
  await picture(screen,'turn-after-reconnect')
  await screen.close()
}

async function mapScreen(master,player,viewer,room,code){
  const source=await post(master,'/api/maps',{name:label,document:{
    version:2,kind:'tiles',width:12,height:8,grid:{visible:true},tiles:[],objects:[],
    zones:[{id:'landing',name:'Открыто',cells:[26],rects:[]},{id:'cellar',name:'Закрыто',cells:[29],rects:[]}],
  }})
  assert.ok(Number.isSafeInteger(source.id)||/^[0-9a-f-]{36}$/.test(source.id))
  cleanup.push(()=>remove(master,'/api/maps/'+source.id))
  const maps=room+'/maps', map=await post(master,maps,{mapId:source.id})
  async function edit(...patches){
    const {maps:current}=await get(master,maps)
    const {revision}=current.find(row=>row.id===map.id)
    await request(master,'PATCH',maps+'/'+map.id,{data:{baseVersion:revision,mutationId:randomUUID(),patches}})
  }
  const display=room+'/map-display'
  async function publish(visible){
    const {display:{revision}}=await get(master,maps)
    await request(master,'PUT',display,{data:{mapId:map.id,visible,revision,
      camera:{fit:false,x:6,y:4,cellPixels:37.5,rotation:90}}})
  }
  const token=(id,x,color)=>({id,kind:'marker',name:id,x,y:2.5,size:1,color})
  await edit(patch(['state','fog'],true),patch(['state','defaultVisibility'],'hidden'),
    patch(['state','zones'],{landing:'visible',cellar:'hidden'}),
    patch(['state','tokens'],[token('landing-token',2.5,'#48dd87'),token('cellar-token',5.5,'#4888ff')]))
  await get(player,maps,403)
  await publish(true)
  const screen=await pageFor(viewer)
  await screen.setViewportSize({width:900,height:600})
  const snapshot='/api/public/sessions/'+code+'/map'
  const [opened]=await Promise.all([response(screen,snapshot,data=>data.map?.id===map.id),render(screen,'/map-screen/'+code)])
  const tokens=data=>data.map.state.tokens.map(row=>row.id).sort()
  assert.deepEqual(tokens(await opened.json()),['landing-token'])
  await mapFrame(screen,'fog',{green:true})
  const [revealed]=await Promise.all([
    response(screen,snapshot,data=>data.map?.state.tokens.length===2),
    edit(patch(['state','zones'],{landing:'visible',cellar:'visible'})),
  ])
  assert.deepEqual(tokens(await revealed.json()),['cellar-token','landing-token'])
  await mapFrame(screen,'revealed',{green:true,blue:true})
  await Promise.all([response(screen,snapshot,data=>data.display.visible===false&&data.map===null),publish(false)])
  await mapFrame(screen,'blackout',{dark:true})
  return {screen,snapshot}
}

try{
  const player=await profile('PLAYER'),master=await profile('MASTER'),viewer=await profile('viewer')
  const {status,commitSha}=await get(viewer,'/api/health')
  assert.equal(status,'ok')
  if(expectedCommit)assert.equal(commitSha,expectedCommit)
  report.commit=commitSha
  const {sources}=await get(viewer,'/api/sources')
  const system=sources.find(row=>row.name==='DND5e')
  const {id:sourceVersionId}=system.versions.find(row=>row.version==='2014')
  const {templates}=await get(viewer,'/api/templates')
  const {id:templateId}=templates.find(row=>/^DND5E?$/i.test(row.name))
  for(const context of [master,player]){
    await request(context,'PUT','/api/account/tutorials',{status:204,data:{
      flowId:'character',sourceKey:'edition:'+sourceVersionId,device:'mobile',revision:59,status:'completed',
    }})
  }
  const {uuid:hero,charId}=await newCharacter(player,templateId,sourceVersionId,label)
  const {uuid:privateHero}=await newCharacter(master,templateId,sourceVersionId,label+' мастер')
  const session=await post(master,'/api/sessions',{name:label,systemId:system.id,sourceVersionId})
  const room='/api/sessions/'+session.uuid, sessionPath='/api/sessions/'+session.id
  assert.ok(Number.isSafeInteger(session.id)&&session.id>0)
  assert.match(session.uuid,/^[0-9a-f-]{36}$/)
  cleanup.push(()=>remove(master,sessionPath))
  const actor='/api/char/'+hero
  await get(master,actor,401)
  await get(player,'/api/char/'+privateHero,401)
  await post(player,room+'/join',{charId},204)
  const {myRole,session:{displayCode}}=await get(master,room)
  assert.equal(myRole,'gm')
  assert.equal((await get(player,room)).myRole,'player')
  assert.match(displayCode,/^[A-Z0-9]{3}-[A-Z0-9]{3}$/i)

  const playerSheet=await pageFor(player),masterSheet=await pageFor(master)
  const route='/char/'+hero+'?tab=personality&session='+session.uuid
  const {version}=await get(player,actor)
  await Promise.all([render(playerSheet,route),render(masterSheet,route)])
  await waitForOrigin(masterSheet,36)
  const stored='Новый причал'
  const [seen,saved]=await Promise.all([
    response(masterSheet,actor,data=>data.data?.values.person_origin===stored),
    saveOrigin(playerSheet,actor,stored),
  ])
  assert.equal(saved.version,version+1)
  assert.equal((await seen.json()).version,version+1)
  await render(playerSheet,route)
  await waitForOrigin(playerSheet)
  assert.equal((await get(player,actor)).data.values.person_origin,stored)
  await Promise.all([picture(playerSheet,'player-sheet'),picture(masterSheet,'master-sheet')])
  await Promise.all([playerSheet.close(),masterSheet.close()])
  report.checks.push('private-sheet-live-update')

  await battle(player,master,viewer,room,displayCode,charId)
  report.checks.push('turn-after-reconnect')
  const {screen,snapshot}=await mapScreen(master,player,viewer,room,displayCode)
  await Promise.all([
    screen.waitForResponse(event=>event.url()===origin+snapshot&&event.status()===404,{timeout:26000}),
    remove(master,sessionPath),
  ])
  await get(master,actor,401)
  await mapFrame(screen,'revoked-display')
  report.checks.push('fog-blackout-display-revocation')
  await screen.close()

  if(expectedCommit)assert.equal((await get(viewer,'/api/health')).commitSha,expectedCommit)
  assert.deepEqual(errors,[])
}finally{
  if(report.checks.length<3){
    await Promise.allSettled(pages.filter(page=>!page.isClosed()).map((page,index)=>picture(page,'failure-'+index)))
  }
  const failures=[]
  for(const clean of cleanup.reverse()){
    try {await clean()} catch(error) {
      if(error.actual!==404)failures.push(error.message)
    }
  }
  report.cleanup=failures
  writeFileSync(join(output,'report.json'),JSON.stringify(report,null,2))
  await browser.close()
  assert.deepEqual(failures,[],'Test data cleanup')
}
console.log('Verified',report)
