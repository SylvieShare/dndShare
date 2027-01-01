// Isolated loopback sites. No production service, saved profile or Vue build.
import assert from 'node:assert/strict'
import {once} from 'node:events'
import {existsSync,mkdirSync,readFileSync,writeFileSync} from 'node:fs'
import {createServer} from 'node:http'
import {join,resolve} from 'node:path'
import {fileURLToPath} from 'node:url'
import {browserHost} from './browser-host.mjs'
import {activateWaiting,offlineEngines,waitingRelease,waitForShell} from './switch-engines.mjs'
import {fixtureApi} from '../../compose/scripts/fixture-api.mjs'
import {databaseBrowser} from '../../compose/scripts/postgres-session.mjs'
import {waitForSavedSheet} from '../../compose/scripts/profile-boundary-smoke.mjs'
import {waitForVampireTabs} from '../../compose/scripts/vampire-smoke.mjs'

const root=fileURLToPath(new URL('../..',import.meta.url))
const [previous,current,output]=process.argv.slice(2)
assert.ok(previous&&current&&output,'Expected two staged run directories and a new output directory')
assert.ok(!existsSync(output),'Keep reports from previous runs')
mkdirSync(output,{recursive:true})
const sites=[previous,current].map(input=>{
  const dir=resolve(input)
  const html=readFileSync(join(dir,'standalone/compose.html'),'utf8')
  const prefix=html.match(/src="\/(static\/compose-[a-f0-9]{24})\/start.js"/)[1]
  return {dir,prefix}
})
assert.notEqual(sites[0].prefix,sites[1].prefix)
const results=[]
let active,api,broken,browser,disconnected
const server=createServer((req,res)=>{
  // A browser's offline emulation may not cover fetches from its service
  // worker process. Disconnect the server as well, including for navigation.
  if(disconnected){
    disconnected[req.url]=(disconnected[req.url]||0)+1
    req.socket.destroy()
    return
  }
  if(req.url.startsWith('/api/'))return api.handle(req,res)
  if(broken && req.url===broken.path){
    broken.hits++
    res.writeHead(200,{'Content-Type':broken.type,'Cache-Control':'no-store'})
    return res.end(broken.bytes)
  }
  active.host.serve(req,res,'standalone','dndshare.ru')
})

// A failed update must become redundant, not merely take a while to install.
async function rejectUpdate(page){
  await page.evaluate(async()=>{
    const reg=await navigator.serviceWorker.ready
    const failed=new Promise((resolve,reject)=>{
      const timer=setTimeout(()=>reject(Error('Update never reached a terminal state')),45000)
      reg.addEventListener('updatefound',()=>{
        const incoming=reg.installing
        function observe(){
          if(incoming.state==='installing')return
          clearTimeout(timer)
          if(incoming.state==='redundant')resolve()
          else reject(Error('Broken release reached '+incoming.state))
        }
        incoming.addEventListener('statechange',observe)
        observe()
      },{once:true})
    })
    await Promise.all([reg.update(),failed])
  })
  assert.ok(broken.hits>0,'Missing fault injection')
  assert.equal(await page.evaluate(prefix=>caches.has('dndshare-shell-'+prefix),active.prefix),false)
}

async function transition(origin,from,to,forward){
  const label=forward?'update':'rollback'
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers:'allow'})
  const result={label,from:from.prefix,to:to.prefix,rejected:[],errors:[],passed:false}
  results.push(result)
  result.blocked=Object.create(null)
  async function offline(enabled){
    disconnected=enabled?result.blocked:null
    await context.setOffline(enabled)
  }
  context.on('page',page=>page.on('pageerror',err=>result.errors.push(err.message)))
  api=fixtureApi(true)
  active=from
  const visit=async(site,offline=false)=>{
    const page=await context.newPage()
    const response=await page.goto(origin+'/char/night')
    assert.ok(response.ok())
    await page.waitForSelector('canvas')
    assert.equal(await page.evaluate(()=>document.baseURI),origin+'/'+site.prefix+'/')
    assert.equal(await page.evaluate(()=>navigator.onLine),!offline)
    await waitForVampireTabs(page,offline?48:0,true)
    return page
  }
  try{
    const old=await visit(from)
    await waitForSavedSheet(old,7,'night',1,0)
    await waitForShell(old,'active',from.prefix)
    active=to
    if(forward){
      for(const fault of [
        {file:'sheet.wasm',type:'application/wasm',bytes:Buffer.from([0,97,115,109,1,0,0,0])},
        {file:'start.js',type:'text/javascript',bytes:'/* incomplete */'},
        {file:'index.html',type:'text/html',bytes:'<script src="/'+to.prefix+'/start.js"></script>'},
      ]){
        const path=fault.file==='index.html'?'/index.html':'/'+to.prefix+'/'+fault.file
        broken={...fault,path,hits:0}
        await rejectUpdate(old)
        result.rejected.push(fault.file)
        broken=null
        await waitForShell(old,'active',from.prefix)
      }
      await offline(true)
      const fallback=await visit(from,true)
      await fallback.close()
      await offline(false)
    }
    await waitingRelease(old,to.prefix)
    const next=await visit(to)
    await waitForShell(next,'waiting',to.prefix)
    // Block the origin itself. Firefox's emulated offline mode intercepts
    // page fetches before the controller, but still allows worker networking.
    const tabs=[[old,join(from.dir,'standalone'),from.prefix],[next,join(to.dir,'standalone'),to.prefix]]
    await offlineEngines(context,'',tabs,{cutNetwork:enabled=>{disconnected=enabled?result.blocked:null}})
    await offline(true)
    const editing=await visit(from,true)
    const mark=api.requests.length
    await editing.mouse.click(282,547,{delay:75})
    const saved=await waitForSavedSheet(editing,7,'night',1,1)
    assert.equal(saved.draft.sending,null)
    await editing.screenshot({path:join(output,label+'-pending.png')})
    const close=()=>Promise.all([old.close(),next.close(),editing.close()])
    if(browser.browserType().name()==='chromium')await activateWaiting(context,to.prefix,close)
    else {
      await close()
      // These engines do not expose service workers via Playwright. Check
      // the actual controller, cache and shell on the next cold navigation.
      await new Promise(resolve=>setTimeout(resolve,750))
    }
    const restored=await visit(to,true)
    await waitForShell(restored,'active',to.prefix)
    const pending=await waitForSavedSheet(restored,7,'night',1,1)
    assert.deepEqual(pending.draft.edits,saved.draft.edits)
    assert.equal(api.requests.length,mark)
    assert.deepEqual(Object.keys(result.blocked).filter(path=>path.startsWith('/static/')),[],
      'The offline engine must use the installed assets of its own release')
    await restored.screenshot({path:join(output,label+'-restored.png')})
    const receipt=restored.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===origin+'/api/char/night/data',{timeout:15000})
    const start=Date.now()
    await offline(false)
    const response=await receipt
    result.deliveryMs=Date.now()-start
    assert.ok(response.ok())
    assert.equal(response.request().postDataJSON().mutationId,saved.draft.edits[0].id)
    assert.equal(api.requests[mark],'GET /user/checkAuth')
    await waitForSavedSheet(restored,7,'night',2,0)
    const final=await (await restored.request.get(origin+'/api/char/night')).json()
    assert.equal(final.version,2)
    assert.equal(final.data.values.health[0],'bashing')
    assert.equal(api.requests.filter(row=>row==='PATCH /char/night/data').length,1)
    assert.deepEqual(result.errors,[])
    result.passed=true
    console.log(label,result)
  }catch(error){
    result.failure=error.message.slice(0,350)
    throw error
  }finally{await context.close()}
}

try{
  for(const site of sites)site.host=await browserHost(root,site.dir,450,{standalone:true})
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  ;({browser}=await databaseBrowser(origin,'standalone-transition'))
  await transition(origin,sites[0],sites[1],true)
  await transition(origin,sites[1],sites[0],false)
}finally{
  writeFileSync(join(output,'report.json'),JSON.stringify(results,null,2))
  await browser?.close()
  server.closeAllConnections()
  server.close()
  await Promise.all(sites.map(site=>site.host?.close()))
}
