// Post-publication only. No account, writes or persistent browser profile.
import assert from 'node:assert/strict'
import {createHash} from 'node:crypto'
import {createRequire} from 'node:module'
import {createReadStream,mkdirSync,readFileSync,writeFileSync} from 'node:fs'
import {join,resolve} from 'node:path'
import {fileURLToPath,pathToFileURL} from 'node:url'

const origin='https://new.dndshare.ru'
const root=fileURLToPath(new URL('../../',import.meta.url))
const hosts=['dndshare.ru','www.dndshare.ru','new.dndshare.ru','legacy.dndshare.ru']
const readJson=filename=>JSON.parse(readFileSync(filename,'utf8'))
const sha256=bytes=>createHash('sha256').update(bytes).digest('hex')

async function releaseSite(directory){
  const archive=readJson(join(directory,'artifact.json'))
  const release=readJson(join(directory,'web/release-info.json'))
  assert.match(archive.commitSha,/^[a-f0-9]{40}$/)
  assert.equal(release.backend.commitSha,archive.commitSha)
  assert.equal(release.webClient,'split')
  const digest=createHash('sha256')
  for await (const chunk of createReadStream(join(directory,'web/release.tar.gz')))digest.update(chunk)
  assert.equal(digest.digest('hex'),archive.archiveSha256)
  const vue=readFileSync(join(directory,'frontend/index.html'))
  assert.equal(sha256(vue),archive.frontendFiles['index.html'])
  const site=join(archive.sourceCheckout,'internal/assets/dist')
  const compose=readFileSync(join(site,'compose.html'))
  const worker=readFileSync(join(site,'dnd-worker.js'))
  const entry=/src="\/(static\/compose-[a-f0-9]{24})\/start[.]js"/.exec(compose.toString())
  assert.ok(entry,'Expected a versioned Compose entry')
  const bundle=entry[1]
  return {sha:archive.commitSha,bundle,vue,compose,worker,start:readFileSync(join(site,bundle,'start.js'))}
}

export async function verifyPublicRouting(site,request=fetch){
  const read=async (host,route)=>{
    const address='https://'+host+route
    const response=await request(address,{redirect:'error',signal:AbortSignal.timeout(15000)})
    assert.equal(response.status,200,host+route)
    return Buffer.from(await response.arrayBuffer())
  }
  return Promise.all(hosts.map(async host=>{
    const [health,html,worker]=await Promise.all([
      read(host,'/api/health'),read(host,'/handbook'),read(host,'/dnd-worker.js'),
    ])
    const meta=JSON.parse(health)
    assert.equal(meta.status,'ok',host)
    assert.equal(meta.commitSha,site.sha,host)
    const preview='https://'+host===origin
    assert.ok(html.equals(preview?site.compose:site.vue),host+' entry differs from the release')
    if(preview){
      assert.ok(worker.equals(site.worker),host+' worker differs from the release')
      assert.ok((await read(host,'/'+site.bundle+'/start.js')).equals(site.start),host+' loader differs from the release')
    }else{
      assert.match(worker.toString(),/registration[.]unregister/,host+' retired worker')
      assert.ok(!worker.includes('self.bundle='),host+' serves a Compose worker')
    }
    return {host,client:preview?'Compose':'Vue',commit:meta.commitSha,
      entrySha256:sha256(html),workerSha256:sha256(worker)}
  }))
}

export function publicRequest(method,address){
  const u=new URL(address)
  if(method!=='GET'||u.username||u.password)return false
  return u.origin===origin || (u.origin==='https://storage.yandexcloud.net' &&
    u.pathname.startsWith('/dndshare/system-item-media/v1/')&&!u.search)
}

export function inspectShell(paths,bundle){
  assert.match(bundle,/^static\/compose-[a-f0-9]{24}$/)
  assert.ok(paths.includes('/index.html'),'Missing offline HTML')
  for(const name of ['sheet.wasm','start.js'])assert.ok(paths.includes('/'+bundle+'/'+name),'Missing '+name)
  assert.ok(paths.every(path=>path==='/index.html'||path.startsWith('/'+bundle+'/')),
    'Unexpected resource in the offline shell')
  return paths.length
}

export async function verifyPreview(sha,bundle,output){
  assert.match(sha,/^[a-f0-9]{40}$/)
  assert.match(bundle,/^static\/compose-[a-f0-9]{24}$/)
  mkdirSync(output,{recursive:true})
  const {chromium}=createRequire(join(root,'compose/scripts/package.json'))('playwright')
  const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM||undefined})
  const errors=[],blocked=[],pages=[]
  const report={sha,bundle,errors,blocked,pages}
  const create=async serviceWorkers=>{
    const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers})
    context.on('page',page=>page.on('pageerror',err=>errors.push(err.message)))
    context.on('response',r=>{if(r.status()>=400)errors.push(r.status()+' '+new URL(r.url()).pathname)})
    await context.route('**/*',route=>{
      const r=route.request()
      if(publicRequest(r.method(),r.url()))return route.continue()
      blocked.push(r.method()+' '+new URL(r.url()).pathname)
      return route.abort()
    })
    return context
  }
  async function visit(page,name,path,width,offline=false){
    await page.setViewportSize({width,height:width===390?915:980})
    const response=await page.goto(origin+path,{waitUntil:'domcontentloaded',timeout:45000})
    assert.equal(response.status(),200)
    if(offline)assert.ok(response.fromServiceWorker())
    await page.waitForSelector('canvas',{timeout:45000})
    await page.waitForSelector('#dnd-loading',{state:'detached',timeout:45000})
    await page.waitForTimeout(3000)
    const result=await page.evaluate(()=>({
      path:location.pathname+location.hash,entry:document.querySelector('script[data-web-switch]')?.src,
      alternate:document.getElementById('dnd-root')?.dataset.alternate,
      wasm:performance.getEntriesByType('resource').filter(r=>r.name.endsWith('.wasm')).map(r=>[r.name.split('/').pop(),r.transferSize])
    }))
    assert.equal(result.alternate,'https://dndshare.ru')
    assert.equal(result.entry,origin+'/'+bundle+'/start.js')
    assert.equal(result.path,path)
    pages.push({name,width,offline,...result})
    await page.screenshot({path:join(output,name+'.png')})
  }
  try{
    const guest=await create('block')
    const status=await guest.request.get(origin+'/api/health',{maxRedirects:0})
    assert.equal(status.status(),200)
    const health=await status.json()
    assert.equal(health.status,'ok')
    assert.equal(health.commitSha,sha)
    const page=await guest.newPage()
    await visit(page,'handbook','/handbook',390)
    await visit(page,'rules','/rules/dnd5e/2014/checks#formula',834)
    await visit(page,'red','/rules/cyberpunk/red#health',1440)
    await guest.close()
    const active=await create('allow')
    const warm=await active.newPage()
    await visit(warm,'online','/rules/dnd5e/2014/checks#formula',390)
    await warm.waitForFunction(()=>navigator.serviceWorker.controller?.state==='activated',null,{timeout:90000})
    const paths=await warm.evaluate(async key=>{
      if(!await caches.has(key))throw Error('Missing current release cache')
      return (await (await caches.open(key)).keys()).map(r=>new URL(r.url).pathname)
    },'dndshare-shell-'+bundle)
    report.cached=inspectShell(paths,bundle)
    await active.setOffline(true)
    await visit(await active.newPage(),'offline-red','/rules/cyberpunk/red#health',390,true)
    assert.deepEqual(errors,[])
    assert.deepEqual(blocked,[])
    report.passed=true
    console.log('Verified guest routes and offline reload',sha,bundle,report.cached)
  }finally{
    await browser.close()
    writeFileSync(join(output,'checks.json'),JSON.stringify(report,null,2))
  }
}

if(process.argv[1]&&pathToFileURL(resolve(process.argv[1])).href===import.meta.url){
  const [first,second,output]=process.argv.slice(2)
  assert.ok(second&&output,'Usage: preview-check.mjs --artifact <release directory> <output>, or <commit> <static/compose-hash> <output>')
  if(first==='--artifact'){
    const site=await releaseSite(resolve(second))
    const hosts=await verifyPublicRouting(site)
    mkdirSync(output,{recursive:true})
    writeFileSync(join(output,'routing.json'),JSON.stringify({composePrefix:site.bundle,hosts},null,2))
    await verifyPreview(site.sha,site.bundle,resolve(output))
  }else await verifyPreview(first,second,resolve(output))
}
