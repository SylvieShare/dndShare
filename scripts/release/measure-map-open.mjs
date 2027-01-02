import assert from 'node:assert/strict'
import {once} from 'node:events'
import {mkdirSync,readdirSync,writeFileSync} from 'node:fs'
import http from 'node:http'
import {fileURLToPath} from 'node:url'
import {join,resolve} from 'node:path'
import {mapAssetFixture} from '../../compose/scripts/map-asset-fixture.mjs'
import {waitForBlue} from '../../compose/scripts/map-frame-check.mjs'
import {databaseBrowser} from '../../compose/scripts/postgres-session.mjs'
import {browserHost} from './browser-host.mjs'
import {median} from './startup-results.mjs'

const signedDisplay=process.argv.includes('--signed-display')
const [before,after,destination,repeats='3']=process.argv.slice(2).filter(arg=>arg!=='--signed-display')
const count=Number(repeats)
assert.ok(before&&after&&destination&&Number.isSafeInteger(count)&&count>0,
  'measure-map-open.mjs <previous web-switch run> <candidate web-switch run> <output> [repeats] [--signed-display]')
const output=resolve(destination)
mkdirSync(output,{recursive:true})
assert.deepEqual(readdirSync(output),[],'Use a new report directory')

const root=fileURLToPath(new URL('../..',import.meta.url))
const hosts={}
const samples=[]
let host,fixture,browser
const server=http.createServer((req,res)=>{
  if(req.url.startsWith('/api/'))return fixture.api.handle(req,res)
  host.serve(req,res,'standalone','dndshare.ru')
})
try {
  const timeout=Math.max(300,count*80)
  hosts.before=await browserHost(root,resolve(before),timeout,{standalone:true})
  hosts.after=await browserHost(root,resolve(after),timeout,{standalone:true})
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  const launch=await databaseBrowser(origin,'map-open')
  browser=launch.browser
  for(let trial=1;trial<=count;trial++){
    // Alternate release order to reduce the effect of warming up the machine.
    for(const mode of trial%2?['before','after']:['after','before']){
      host=hosts[mode]
      for(const screen of ['editor','display']){
        fixture=mapAssetFixture({fogged:true,signedIn:screen==='editor'||signedDisplay})
        fixture.publish()
        const context=await launch.newContext('allow')
        try {
          const page=await context.newPage()
          const errors=[]
          page.on('pageerror',err=>errors.push(err.message))
          const path=screen==='editor'?'/maps/editor/library':'/map-screen/DEMO'
          const expected=screen==='editor'?fixture.newer:fixture.publicNewer
          const asset=page.waitForResponse(r=>r.url()===origin+expected&&r.ok(),{timeout:24000})
          await page.goto(origin+path,{waitUntil:'commit'})
          await asset
          await page.waitForSelector('#dnd-root canvas')
          await waitForBlue(page)
          // The first sampled frame with the published texture is an upper bound.
          const timing=await page.evaluate(()=>{
            const entries=performance.getEntriesByType('resource')
            return {firstTexturedFrame:Math.round(performance.now()),
              staticTransfer:entries.filter(row=>new URL(row.name).pathname.startsWith('/static/'))
                .reduce((sum,row)=>sum+row.transferSize,0)}
          })
          const hasExpectedDecals=()=>fixture.decalHits.includes(fixture.shownDecal) &&
            (screen==='display' || fixture.decalHits.includes(fixture.hiddenDecal))
          for(let i=0;i<35&&!hasExpectedDecals();i++)await page.waitForTimeout(100)
          assert.ok(hasExpectedDecals(),'The visible decal must be loaded')
          const ids=fixture.assetHits.map(url=>new URL(url,origin).pathname.split('/').at(-2))
          assert.deepEqual([...new Set(ids)].sort(),
            (screen==='editor'?[fixture.changing,fixture.stable]:[fixture.changing]).sort())
          if(screen==='display'){
            assert.ok(fixture.assetHits.every(url=>url.startsWith(fixture.publicPath+'/')))
            assert.ok(!fixture.decalHits.includes(fixture.hiddenDecal))
            assert.ok(!fixture.api.requests.includes('GET /maps/models'))
          }
          assert.deepEqual(errors,[])
          await page.screenshot({path:join(output,mode+'-'+screen+'-'+trial+'.png')})
          const sample={trial,mode,screen,...timing,models:[...fixture.assetHits],decals:[...fixture.decalHits]}
          if(screen==='display' && trial===1){
            fixture.reveal()
            const revealed=()=>fixture.assetHits.some(url=>url.includes('/'+fixture.stable+'/')) &&
              fixture.decalHits.includes(fixture.hiddenDecal)
            for(let i=0;i<70&&!revealed();i++)await page.waitForTimeout(140)
            assert.ok(revealed(),'The newly visible model and decal must be loaded')
            await page.screenshot({path:join(output,mode+'-display-revealed.png')})
            sample.revealed=true
          }
          samples.push(sample)
          writeFileSync(join(output,'samples.json'),JSON.stringify(samples,null,2))
          console.log(mode,screen,trial,timing.firstTexturedFrame,timing.staticTransfer)
        }finally{await context.close()}
      }
    }
  }
  const summary=Object.fromEntries(['editor','display'].map(screen=>[
    screen,Object.fromEntries(['before','after'].map(mode=>{
      const rows=samples.filter(row=>row.screen===screen&&row.mode===mode)
      assert.equal(rows.length,count)
      return [mode,{medianMs:median(rows.map(row=>row.firstTexturedFrame)),
        samplesMs:rows.map(row=>row.firstTexturedFrame),
        staticTransferBytes:median(rows.map(row=>row.staticTransfer)),
        modelRequests:rows.map(row=>row.models.length),decalRequests:rows.map(row=>row.decals.length)}]
    })),
  ]))
  writeFileSync(join(output,'summary.json'),JSON.stringify({
    browser:browser.browserType().name(),version:browser.version(),trials:count,signedDisplay,screens:summary,
  },null,2))
  console.log('Verified visible model and decal requests on both builds',output)
}finally{
  await browser?.close()
  server.closeAllConnections()
  server.close()
  await Promise.all(Object.values(hosts).map(host=>host.close()))
}
