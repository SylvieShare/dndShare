// Only the signed-in fixture started by smoke.mjs --dev --signed-in --serve.
import {createRequire} from 'node:module'
import {writeFileSync,mkdirSync} from 'node:fs'
import {strict as assert} from 'node:assert'
const {chromium}=createRequire(new URL('../../frontend/package.json',import.meta.url))('playwright')
const origin='http://127.0.0.1:18645'
const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM||undefined,
  args:['--enable-unsafe-swiftshader']})
const samples=[]
try {
  for(let n=0;n<4;n++){
    const page=await browser.newPage({viewport:{width:390,height:915},locale:'ru-RU'})
    await page.route('**/*',route=>new URL(route.request().url()).origin===origin?route.continue():route.abort())
    const errors=[]
    page.on('pageerror',err=>errors.push(err.message))
    const loaded=page.waitForResponse(r=>r.url()===origin+'/api/char/hero'&&r.ok())
    await page.goto(origin+'/#/char/hero')
    await (await loaded).finished()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2000)
    const timing=await page.evaluate(()=>{
      const resources=performance.getEntriesByType('resource')
      return {sheetResponseMs:Math.round(resources.find(r=>r.name.endsWith('/api/char/hero')).responseEnd),
        wasmBytes:resources.filter(r=>r.name.endsWith('.wasm')).reduce((n,r)=>n+r.encodedBodySize,0)}
    })
    const session=await page.context().newCDPSession(page)
    await page.evaluate(()=>{
      window.framesMs=[]
      let then=performance.now()
      const frame=now=>{if(now>then)window.framesMs.push(now-then);then=now;window.measure=requestAnimationFrame(frame)}
      window.measure=requestAnimationFrame(frame)
    })
    const touch=(type,x)=>session.send('Input.dispatchTouchEvent',{type,touchPoints:type==='touchEnd'?[]:[{x,y:475}]})
    for(const [a,b] of [[340,50],[50,340]]){
      await touch('touchStart',a)
      for(let i=1;i<=16;i++)await touch('touchMove',a+(b-a)*i/16)
      await touch('touchEnd')
      await page.waitForTimeout(600)
    }
    const frames=await page.evaluate(()=>{cancelAnimationFrame(window.measure);return window.framesMs.sort((a,b)=>a-b)})
    assert(frames.length>4)
    assert.deepEqual(errors,[])
    const heap=await session.send('Runtime.getHeapUsage')
    samples.push({...timing,frames:frames.length,p95RafMs:Math.round(frames[Math.ceil(frames.length*.95)-1]),
      jsHeapMiB:Math.round(heap.usedSize/1048576),backingStoreMiB:Math.round(heap.backingStorageSize/1048576)})
    await page.close()
  }
  mkdirSync(new URL('../build/',import.meta.url),{recursive:true})
  writeFileSync(new URL('../build/client-measurements.json',import.meta.url),JSON.stringify(samples,null,2))
  console.table(samples)
} finally { await browser.close() }
