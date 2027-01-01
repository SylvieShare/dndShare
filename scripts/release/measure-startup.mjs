import {createRequire} from 'node:module'
import {fileURLToPath} from 'node:url'
import {join,resolve} from 'node:path'
import fs from 'node:fs'
import http from 'node:http'
import assert from 'node:assert/strict'
import {startupSummary} from './startup-results.mjs'
import {browserHost} from './browser-host.mjs'
import {fixtureApi} from '../../compose/scripts/fixture-api.mjs'

// Two staged web-switch directories, identical loopback API and browser build.
// Capture visual convergence separately from Resource Timing and server body sizes.
const root=fileURLToPath(new URL('../../',import.meta.url))
const standalone=process.argv.includes('--standalone')
const mode=standalone?'standalone':'primary'
const [before,after,profile='local',target='both',repeats='3']=process.argv.slice(2).filter(arg=>arg!=='--standalone')
const destinations=target==='both'?['chars','handbook']:[target]
const count=Number(repeats)
assert.ok(before && after && ['local','network'].includes(profile) &&
  destinations.every(d=>['chars','handbook'].includes(d)) && Number.isSafeInteger(count) && count>0,
  'measure-startup.mjs <before> <after> [local|network] [both|chars|handbook] [repeats] [--standalone]')
fs.mkdirSync(join(root,'build'),{recursive:true})
const qa=fs.mkdtempSync(join(root,'build','startup-'+profile+'-'))
const {chromium}=createRequire(join(root,'compose/scripts/package.json'))('playwright')
const hosts={}
let host,api,browser
let ledger=[]
const server=http.createServer((req,res)=>{
 if(req.url.startsWith('/api/'))return api.handle(req,res)
 const item={name:req.url.split('/').pop(),bytes:0}
 ledger.push(item)
 const send=res.write,head=res.writeHead
 res.writeHead=function(status,headers,...args){
  item.code=status;item.coding=headers?.['content-encoding']??'plain'
  return head.call(this,status,headers,...args)
 }
 res.write=function(data,...args){item.bytes+=data.length;return send.call(this,data,...args)}
 host.serve(req,res,mode,'dndshare.ru')
})
const results=[]
try{
 const timeoutSeconds=Math.max(300,30*count*destinations.length)
 hosts.before=await browserHost(root,resolve(before),timeoutSeconds,{standalone})
 hosts.after=await browserHost(root,resolve(after),timeoutSeconds,{standalone})
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
 const url='http://localhost:'+server.address().port
 browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM,args:['--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost, EXCLUDE 127.0.0.1']})
 const analyser=await browser.newPage()
 for(let i=1;i<=count;i++)for(const dest of destinations)for(const client of i%2?['before','after']:['after','before']){
  api=fixtureApi(dest==='chars')
  host=hosts[client]
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915}})
  await context.addInitScript(()=>{
   // Mark shell removal separately from first paint and the final visual frame.
   const observer=new MutationObserver(changes=>{
    if(changes.some(change=>Array.from(change.removedNodes).some(node=>node.id==='dnd-loading'))){
     performance.mark('shell-removed')
     observer.disconnect()
    }
   })
   observer.observe(document,{subtree:true,childList:true})
  })
  const page=await context.newPage()
  const errors=[]
  page.on('pageerror',e=>errors.push(e.message))
  const cdp=await context.newCDPSession(page)
  if(profile==='network'){
   await cdp.send('Network.enable')
   await cdp.send('Network.emulateNetworkConditions',{offline:false,latency:60,downloadThroughput:2500000,uploadThroughput:1000000})
  }
  let frames=[]
  cdp.on('Page.screencastFrame',({data,metadata,sessionId})=>{
   cdp.send('Page.screencastFrameAck',{sessionId}).catch(()=>{})
   frames.push({ts:metadata.timestamp*1000,data})
  })
  for(const phase of ['cold','warm']){
   ledger=[];frames=[]
   await cdp.send('Page.startScreencast',{format:'png',maxWidth:390,maxHeight:915,everyNthFrame:1})
   const expected=dest==='chars'?'/api/chars':'/api/item-types'
   const response=page.waitForResponse(r=>new URL(r.url()).pathname===expected&&r.ok(),{timeout:12000}).catch(()=>null)
   if(phase==='cold')await page.goto(url+'/'+dest,{waitUntil:'commit'})
   else await page.reload({waitUntil:'commit'})
   await page.waitForSelector('canvas',{timeout:14000})
   const replied=await response
   await page.waitForTimeout(2100)
   await cdp.send('Page.stopScreencast')
   const info=await page.evaluate(expected=>{
    const resources=performance.getEntriesByType('resource')
    const getBytes=rows=>rows.reduce((n,r)=>n+r.transferSize,0)
    const timings=resources.map(r=>({path:new URL(r.name).pathname,start:Math.round(r.startTime),
      end:Math.round(r.responseEnd),bytes:r.transferSize}))
    const auth=timings.find(r=>r.path==='/api/user/checkAuth')
    const content=timings.find(r=>r.path===expected)
    const modules=timings.filter(r=>/\/[a-f0-9]+[.]wasm$/.test(r.path))
    const shell=performance.getEntriesByName('shell-removed')[0]
    return {timings,modulesEnd:modules.length?Math.max(...modules.map(r=>r.end)):null,
     shellRemoved:shell?Math.round(shell.startTime):null,auth,content,
     start:performance.timeOrigin,bytes:getBytes(resources),assets:getBytes(resources.filter(r=>!r.name.includes('/api/'))),
     resources:resources.length, wasm:resources.filter(r=>r.name.endsWith('.wasm')).map(r=>[r.name.split('/').pop(),r.transferSize]),
     serviceWorker:!!navigator.serviceWorker?.controller}
   },expected)
   const name=client+'-'+dest+'-'+phase+'-'+i
   const ref=(await page.screenshot({path:join(qa,name+'.png')})).toString('base64')
   const samples=frames.filter(f=>f.ts>=info.start)
   const scores=await analyser.evaluate(async ({samples,ref})=>{
    const canvas=document.createElement('canvas')
    canvas.width=130;canvas.height=305
    const ctx=canvas.getContext('2d',{willReadFrequently:true})
    async function read(data){
     const im=new Image()
     im.src='data:image/png;base64,'+data
     await im.decode()
     ctx.drawImage(im,0,0,130,305)
     return ctx.getImageData(0,0,130,305).data
    }
    const final=await read(ref)
    const result=[]
    for(const frame of samples){
     const actual=await read(frame.data)
     let changed=0
     for(let j=0;j<actual.length;j+=4){
      if(Math.max(Math.abs(actual[j]-final[j]),Math.abs(actual[j+1]-final[j+1]),Math.abs(actual[j+2]-final[j+2]))>16)changed++
     }
     result.push(changed/(130*305))
    }
    return result
   },{samples,ref})
   const stable=scores.findLastIndex(d=>d>.012)+1
   const ms=stable>0&&stable<samples.length?Math.round(samples[stable].ts-info.start):null
   const entry={name,ms,profile,mode,ledger,staticBytes:ledger.reduce((n,r)=>n+r.bytes,0),api:!!replied,...info,errors:[...errors],frames:samples.map((f,k)=>[Math.round(f.ts-info.start),Number(scores[k].toFixed(4))])}
   results.push(entry)
   fs.writeFileSync(join(qa,'startup-'+count+'.json'),JSON.stringify(results,null,2))
   console.log(name,ms,info.bytes,entry.api,errors.length,samples.length)
   assert.ok(replied,'Missing fixture response '+expected)
   assert.ok(info.shellRemoved!=null && info.modulesEnd!=null && info.content,'Missing startup timings for '+name)
   assert.equal(errors.length,0)
  }
  await context.close()
 }
 const summary=startupSummary(results,destinations,count)
 fs.writeFileSync(join(qa,'summary.json'),JSON.stringify(summary,null,2))
 console.log('Measurements and screenshots:',qa)
}finally{await browser?.close();server.closeAllConnections();server.close();await Promise.all(Object.values(hosts).map(h=>h.close()))}
