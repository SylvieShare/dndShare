// Exercise the two release entry points on separate loopback origins with a fixture API.
import fs from 'node:fs'
import path from 'node:path'
import http from 'node:http'
import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
import {fileURLToPath} from 'node:url'
import {textureSmoke} from '../../compose/scripts/texture-smoke.mjs'
import {fixtureApi} from '../../compose/scripts/fixture-api.mjs'
import {stageWebClient} from './web-client.mjs'

const root = fileURLToPath(new URL('../../', import.meta.url))
const {chromium} = createRequire(path.join(root,'compose/scripts/package.json'))('playwright')
const vue = path.resolve(process.argv[2] || path.join(root,'frontend/target/dist'))
const compose = path.join(root,'compose/shared/build/dist/wasmJs/productionExecutable')
const base = path.join(root,'build','web-switch')
fs.mkdirSync(base,{recursive:true})
const output = fs.mkdtempSync(path.join(base,'run-'))
let api = fixtureApi(false)
const source = fs.readFileSync(path.join(vue, 'index.html'))
for (const client of ['vue','split']) {
  const assets = path.join(output,client)
  fs.cpSync(vue,assets,{recursive:true})
  console.log(stageWebClient({client,assets,compose}))
}
assert.deepEqual(source,fs.readFileSync(path.join(output,'vue/index.html')))
const types = {'.css':'text/css','.js':'application/javascript','.html':'text/html','.wasm':'application/wasm',
  '.json':'application/json','.webp':'image/webp','.xml':'application/xml','.woff2':'font/woff2','.ttf':'font/ttf','.svg':'image/svg+xml'}
let active = 'vue'
const server = http.createServer((req,res)=>{
  const {pathname} = new URL(req.url,'http://127.0.0.1')
  if (pathname.startsWith('/api/')) return api.handle(req,res)
  const dir = path.join(output,active)
  const preview = active === 'split' && req.headers.host.startsWith('127.0.0.1:')
  if (pathname === '/compose.html' || (pathname === '/dnd-worker.js' && !preview)) return res.writeHead(404).end()
  const entry = pathname === '/index.html' || !path.extname(pathname)
  const file = path.resolve(dir,entry ? (preview ? 'compose.html' : 'index.html') : '.'+pathname)
  if (!file.startsWith(dir+path.sep) || !fs.existsSync(file) || !fs.statSync(file).isFile()) return res.writeHead(404).end()
  res.writeHead(200,{'Content-Type':types[path.extname(file)]||'application/octet-stream',
    'Cache-Control':pathname.startsWith('/static/')?'public,max-age=31536000,immutable':'no-cache'})
  fs.createReadStream(file).pipe(res)
})
await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
const origin='http://127.0.0.1:'+server.address().port
const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM || undefined})
try {
  const page=await browser.newPage({locale:'ru-RU',viewport:{width:412,height:915}})
  const errors=[]
  page.setDefaultTimeout(15000)
  page.on('pageerror',e=>errors.push(e.message))
  page.on('response', r=>{
    const route = new URL(r.url()).pathname
    if (r.status()>=400 && !route.startsWith('/api/') && route!=='/favicon.ico') errors.push(route)
  })
  async function check(url, selector, name) {
    await page.goto(origin+url)
    try { await page.locator(selector).first().waitFor({state:'visible'}) }
    catch (failure) {
      console.error(errors,await page.evaluate(()=>[document.body.innerText,location.href,document.baseURI,typeof window.dndSheet,typeof window.dndDecodeBasis]))
      throw failure
    }
    await page.waitForTimeout(1000)
    await page.screenshot({path:path.join(output,name+'.png')})
    if (selector === '#dnd-root canvas') {
      assert.equal(await page.locator('#app').count(),0)
    } else {
      assert.equal(await page.locator('#dnd-root').count(),0)
    }
  }
  await check('/','.home-hero','vue')
  active='split'
  const wasmLoad = page.waitForResponse(r=>r.url().endsWith('.wasm') && r.headers()['content-type']==='application/wasm')
  await check('/','#dnd-root canvas','compose')
  await wasmLoad
  await check('/handbook','#dnd-root canvas','direct')
  const search=page.waitForRequest(req=>{const url=new URL(req.url());return url.pathname==='/api/items/search'&&url.searchParams.get('q')==='Огонь'&&url.searchParams.get('typeId')==='5'&&url.searchParams.get('sourceVersionId')==='2'})
  await check('/handbook/objects?type=5&q='+encodeURIComponent('Огонь')+'&sourceVersionId=2','#dnd-root canvas','query')
  await search
  assert.deepEqual(source,fs.readFileSync(path.join(output,'split','index.html')))
  const main=await browser.newPage()
  await main.goto(origin.replace('127.0.0.1','localhost')+'/handbook')
  await main.locator('.hb-landing').waitFor({state:'visible'})
  assert.equal(await main.locator('#dnd-root').count(),0)
  await main.close()
  const fallback = await browser.newPage()
  try {
    await fallback.addInitScript(() => { window.WebAssembly.validate = () => false })
    await fallback.goto(origin+'/')
    await fallback.locator('a[href^="https://dndshare.ru/"]').waitFor({state:'visible', timeout:15000})
    assert.equal(await fallback.locator('canvas').count(),0)
  } finally { await fallback.close() }
  const rules = page.waitForResponse(r=>r.url().endsWith('/files/rules-2014.json') && r.ok())
  await check('/#/rules/dnd5e/2014/basics','#dnd-root canvas','article')
  await rules
  // Test actual texture decoding through the staged base path. The preview
  // index.html is not the entry point when Compose is served on the preview host.
  assert.equal(await page.evaluate(()=>typeof window.dndDecodeBasis),'function','Missing Basis Universal bridge')
  assert.equal(await page.evaluate(()=>typeof window.BASIS),'undefined','Transcoder loaded before maps')
  api=fixtureApi(true)
  const textureRequests=[]
  page.on('response',response=>{
    const route=new URL(response.url()).pathname
    if(route.includes('/basis_transcoder.'))textureRequests.push([route,response.status()])
  })
  await textureSmoke(page,origin+'/',async (name,delay=850)=>{
    await page.waitForTimeout(delay)
    await page.screenshot({path:path.join(output,name+'.png')})
  },api.requests)
  assert.ok(textureRequests.some(([file,status])=>file.endsWith('/basis_transcoder.wasm') && status===200))
  assert.ok(textureRequests.every(([file,status])=>file.startsWith('/static/compose-') && status===200))
  await page.waitForFunction(()=>navigator.serviceWorker.controller!==null,undefined,{timeout:45000})
  async function checkEngine(){
    const result=await page.evaluate(async()=>JSON.parse(await window.dndSheet(JSON.stringify({version:1,system:'DND5',values:{},entries:{}}))))
    assert.equal(result.version,1,JSON.stringify(result))
  }
  await checkEngine()
  await page.context().setOffline(true)
  try {
    await page.goto(origin+'/char/example')
    await page.waitForFunction(()=>typeof window.dndSheet==='function')
    await checkEngine()
  } finally { await page.context().setOffline(false) }
  api=fixtureApi(false)
  active='vue'
  await check('/','.home-hero','rollback')
  assert.deepEqual(errors,[])
  assert.deepEqual(source,fs.readFileSync(path.join(vue,'index.html')))
  console.log('Vue on the main origin, Compose on the preview origin, Vue-only rollback OK',output)
} finally {
  await browser.close()
  server.closeAllConnections()
  server.close()
}
