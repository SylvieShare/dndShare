import assert from 'node:assert/strict'
import {once} from 'node:events'
import {readFileSync,mkdirSync} from 'node:fs'
import http from 'node:http'
import {databaseBrowser,json} from '../../compose/scripts/postgres-session.mjs'
import {recoverVueEdit} from './switch-prior.mjs'
import {waitForShell} from './switch-engines.mjs'
import {offlineOriginEdit,waitForOrigin} from '../../compose/scripts/offline-origin-edit.mjs'
import {join} from 'node:path'

const {previous,candidate,candidateMode,hero,session,output}=JSON.parse(readFileSync(0,'utf8'))
for(const port of [previous,candidate])assert.ok(Number.isInteger(port)&&port>0&&port<=65535)
assert.notEqual(previous,candidate)
assert.ok(['split','primary','standalone'].includes(candidateMode))
const candidateHost=candidateMode==='split'?'new.dndshare.ru':'dndshare.ru'
assert.match(hero,/^[a-f0-9-]{36}$/)
assert.ok(output)
mkdirSync(output,{recursive:true})

const requests=[]
let onCompose=false,disconnected=false,browser
const server=http.createServer((req,res)=>{
  if(disconnected){
    req.socket.destroy()
    return
  }
  if(!req.url.startsWith('/')||req.url.startsWith('//')){
    res.writeHead(400).end()
    return
  }
  if(req.url.startsWith('/api/'))requests.push(req.method+' '+req.url.split('?')[0].slice(4))
  const host=onCompose?candidateHost:'dndshare.ru'
  const upstream=http.request({hostname:'127.0.0.1',port:onCompose?candidate:previous,
    path:req.url,method:req.method,headers:{...req.headers,host}},reply=>{
    res.writeHead(reply.statusCode,reply.headers)
    reply.pipe(res)
  })
  upstream.on('error',()=>{if(!res.headersSent)res.writeHead(502);res.end()})
  res.once('close',()=>upstream.destroy())
  req.pipe(upstream)
})

try{
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  const launch=await databaseBrowser(origin,'binary-handoff')
  browser=launch.browser
  async function authenticate(context){
    await context.addCookies(Object.entries(session).map(([name,value])=>({name,value,url:origin,
      httpOnly:true,sameSite:'Lax'})))
    const auth=await json(await context.request.get(origin+'/api/user/checkAuth'))
    assert.ok(auth.auth)
    for(const device of ['desktop','mobile']){
      const guide=await context.request.put(origin+'/api/account/tutorials',{data:{
        flowId:'character',sourceKey:'edition:1',device,revision:59,status:'completed'}})
      assert.equal(guide.status(),204)
    }
    return auth.user.id
  }
  async function afterRestore(page,owner,sheet){
    const actor=origin+'/api/char/'+hero
    const sheetURL=origin+'/char/'+hero+'?tab=personality'
    const shot=name=>page.screenshot({path:join(output,'compose-'+name+'.png')})
    await page.setViewportSize({width:390,height:915})
    await page.goto(sheetURL,{waitUntil:'domcontentloaded'})
    await page.waitForSelector('#dnd-root canvas')
    await page.waitForSelector('#dnd-loading',{state:'detached'})
    await waitForOrigin(page)
    const bundle=await page.evaluate(()=>new URL(document.baseURI).pathname.slice(1,-1))
    await waitForShell(page,'active',bundle)

    const countEdits=()=>requests.filter(line=>line==='PATCH /char/'+hero+'/data').length
    const expected=countEdits()+1
    const value='Северный следопыт'
    // Drop connections at the origin so browser routing and offline emulation
    // cannot bypass the service worker when reloading the document.
    const saved=await offlineOriginEdit(page,{actor,hero,owner,version:sheet.version,value,shot,
      cutNetwork:offline=>{disconnected=offline}})
    onCompose=false
    await page.evaluate(async()=>{await (await navigator.serviceWorker.ready).update()})
    await waitForShell(page,'retired')
    const opened=page.waitForResponse(r=>r.url()===actor&&r.request().method()==='GET'&&r.ok(),{timeout:15000})
    await page.goto(sheetURL,{waitUntil:'domcontentloaded'})
    await page.waitForSelector('#app')
    const visible=await (await opened).json()
    const rolledBack=await json(await page.request.get(actor))
    assert.equal(rolledBack.version,saved.version,'The previous binary must read the persisted current version')
    assert.equal(rolledBack.data.values.person_origin,value)
    assert.equal(visible.version,saved.version,'Vue fetched an older document than the API returns')
    assert.equal(visible.data.values.person_origin,value)
    const field=page.locator('[data-sheet-field="person_origin"] .input-text-view')
    await field.waitFor({timeout:15000})
    const refreshedCache=await field.innerText()!==value
    if(refreshedCache){
      await page.screenshot({path:join(output,'vue-before-cache-refresh.png')})
      const key='account:'+owner+':http:/api/char/'+hero
      await page.waitForFunction(({key,version})=>new Promise((resolve,reject)=>{
        const open=indexedDB.open('dndshare-local')
        open.onerror=()=>reject(open.error)
        open.onsuccess=()=>{
          const db=open.result
          const row=db.transaction('records','readonly').objectStore('records').get(key)
          row.onsuccess=()=>{db.close();resolve(row.result?.payload?.version===version)}
          row.onerror=()=>{db.close();reject(row.error)}
        }
      }),{key,version:saved.version},{timeout:10000,polling:150})
      await page.reload({waitUntil:'domcontentloaded'})
    }
    await field.filter({hasText:value}).waitFor({timeout:15000})
    assert.equal(await field.innerText(),value)
    if(refreshedCache)console.log('Vue required reopening after refreshing its previous cache')
    await page.screenshot({path:join(output,'vue-after-compose-edit.png')})
    assert.equal(countEdits(),expected)
    console.log('One Compose edit survived an offline reload and was displayed by Vue after rollback')
  }
  await recoverVueEdit(browser,origin,output,requests,mode=>{onCompose=mode!=='split'},
    false,{hero,authenticate,afterRestore})
  console.log('Verified the same browser session on one origin',candidateMode,candidateHost)
}finally{
  await browser?.close()
  server.closeAllConnections()
  server.close()
}
