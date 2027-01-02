import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {once} from 'node:events'
import http from 'node:http'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import {browserHost} from '../../scripts/release/browser-host.mjs'
import {waitForOrigin} from './offline-origin-edit.mjs'
import {databaseBrowser,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'
import {waitForPrimaryAction} from './canvas-actions.mjs'

const [origin,hero]=process.argv.slice(2)
assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
assert.match(hero,/^[a-f0-9-]{36}$/)
const site=process.env.DND_COMPOSE_RELEASE
assert.equal(path.basename(site),'split')
const output=path.join(process.env.DND_COMPOSE_OUTPUT,'mixed-party')
mkdirSync(output,{recursive:true})
const host=await browserHost(fileURLToPath(new URL('../..',import.meta.url)),path.dirname(site))
const vueServer=http.createServer((req,res)=>{
  if(!req.url.startsWith('/') || req.url.startsWith('//')){
    res.writeHead(400).end()
    return
  }
  if(!req.url.startsWith('/api/'))return host.serve(req,res,'split','dndshare.ru')
  const upstream=http.request(origin+req.url,{method:req.method,headers:req.headers},reply=>{
    res.writeHead(reply.statusCode,reply.headers)
    reply.pipe(res)
  })
  upstream.on('error',()=>{if(!res.headersSent)res.writeHead(502);res.end()})
  res.once('close',()=>upstream.destroy())
  req.pipe(upstream)
})

let browser
try {
  vueServer.listen(0,'127.0.0.1')
  await once(vueServer,'listening')
  const legacy='http://127.0.0.1:'+vueServer.address().port
  browser=(await databaseBrowser(origin,'mixed-party')).browser
  const errors=[]
  async function login(base,role,viewport) {
    const context=await browser.newContext({locale:'ru-RU',viewport,serviceWorkers:'block'})
    await context.route(/^https:/,route=>route.abort())
    const {user}=await json(await context.request.post(base+'/api/user/auth',
      {data:{login:'release-'+role,password:'local-'+role+'-pass'}}))
    assert.ok(user?.id)
    const page=await context.newPage()
    page.on('pageerror',error=>errors.push(error.message))
    return {context,page,user}
  }
  const owner=await login(legacy,'owner',{width:1280,height:940})
  const master=await login(origin,'guest',{width:390,height:915})
  const vue=owner.page, compose=master.page
  assert.equal((await vue.request.put(legacy+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:1',device:'desktop',revision:59,status:'completed',
  }})).status(),204)
  const original=legacy+'/api/char/'+hero
  const actor=origin+'/api/char/'+hero
  const traffic=[]
  for(const [label,page] of [['vue',vue],['compose',compose]]){
    page.on('response',r=>{
      const address=new URL(r.url())
      if(address.pathname.startsWith('/api/char/'+hero)||address.pathname.endsWith('/live'))
        traffic.push([label,r.status(),r.request().method(),address.pathname])
    })
  }
  assert.equal((await compose.request.get(actor)).status(),401)
  const {uuid}=await json(await compose.request.post(origin+'/api/sessions',
    {data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
  const room='/api/sessions/'+uuid
  const {chars}=await json(await vue.request.get(legacy+'/api/chars'))
  assert.equal((await vue.request.post(legacy+room+'/join',
    {data:{charId:chars.find(row=>row.uuid===hero).id}})).status(),204)
  assert.equal((await json(await compose.request.get(origin+room))).myRole,'gm')
  assert.equal((await json(await vue.request.get(legacy+room))).myRole,'player')
  const initial=await json(await vue.request.get(original))
  const stream=(page,base)=>page.waitForResponse(r=>r.url().startsWith(base+room+'/live')&&r.ok(),{timeout:22000})
  const opening=[
    stream(vue,legacy), stream(compose,origin),
    vue.goto(legacy+'/char/'+hero+'?tab=personality&session='+uuid,{waitUntil:'domcontentloaded'}),
    compose.goto(origin+'/char/'+hero+'?tab=personality&session='+uuid,{waitUntil:'domcontentloaded'}),
  ]
  await Promise.all(opening)
  await compose.waitForSelector('#dnd-root canvas')
  await waitForOrigin(compose,36)
  const field=vue.locator('[data-sheet-field="person_origin"]')
  const view=field.locator('.input-text-view')
  assert.equal((await view.innerText()).trim(),'Гавань')
  const clip={x:28,y:316,width:149,height:24}
  const before=await compose.screenshot({clip})

  const ownerSaved=vue.waitForResponse(r=>r.url()===original+'/data'&&r.request().method()==='PATCH'&&r.ok())
  const relayed=compose.waitForResponse(async r=>r.url()===actor&&r.ok()&&
    (await r.json()).data.values.person_origin==='Следопыт',{timeout:15000}).catch(error=>error)
  await field.locator('.field-edit-btn').click()
  await field.locator('input').fill('Следопыт')
  await field.locator('input').press('Tab')
  const update=await json(await ownerSaved)
  assert.equal(update.version,initial.version+1)
  const received=await relayed
  if(received instanceof Error){
    console.error(traffic, 'visible',await compose.evaluate(()=>document.visibilityState),
      'persisted origin',(await json(await vue.request.get(original))).data.values.person_origin)
    await compose.screenshot({path:path.join(output,'relay-failure.png')})
    throw received
  }
  await waitForOrigin(compose,36)
  const painted=Date.now()+8000
  while((await compose.screenshot({clip})).equals(before)){
    assert.ok(Date.now()<painted,'The visible master field did not update')
    await compose.waitForTimeout(100)
  }

  const tap=async(x,y)=>{await compose.mouse.click(x,y,{delay:60});await compose.waitForTimeout(620)}
  async function enter(value){
    await tap(92,312)
    await tap(90,807)
    await compose.keyboard.press('Control+KeyA')
    await compose.keyboard.insertText(value)
  }
  const masterSaved=compose.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH'&&r.ok())
  await enter('Проводник')
  await tap(315,886)
  const saved=await json(await masterSaved)
  assert.equal(saved.version,initial.version+2)
  await view.filter({hasText:'Проводник'}).waitFor({timeout:15000})
  assert.equal((await view.innerText()).trim(),'Проводник')
  const keys=(await profileRecords(compose)).keys
  assert.ok(!keys.some(key=>key.endsWith(':sheet:'+hero)))

  await enter('Черновик без сохранения')
  let extraWrites=0
  compose.on('request',r=>{if(r.url()===actor+'/data'&&r.method()==='PATCH')extraWrites++})
  assert.equal((await vue.request.delete(legacy+room+'/leave')).status(),204)
  try {
    await waitForPrimaryAction(compose,305,159)
  } catch(error) {
    await compose.screenshot({path:path.join(output,'revocation-failure.png')})
    throw error
  }
  await compose.screenshot({path:path.join(output,'after-revocation.png')})
  const sessions=compose.waitForResponse(r=>r.url()===origin+'/api/sessions'&&r.ok(),{timeout:10000})
  await tap(305,159)
  await sessions
  assert.equal(new URL(compose.url()).hash,'#/sessions')
  assert.equal((await compose.request.get(actor)).status(),401)
  assert.equal((await json(await compose.request.get(origin+'/api/user/checkAuth'))).user.id,master.user.id)
  assert.equal((await json(await vue.request.get(original))).data.values.person_origin,'Проводник')
  assert.equal(extraWrites,0)
  assert.deepEqual(errors,[])
  console.log('Verified Vue owner and Compose master reading each other’s edits, with final revocation in the master view')
} finally {
  await browser?.close()
  vueServer.closeAllConnections()
  vueServer.close()
  await host.close()
}
