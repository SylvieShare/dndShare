import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {createHash} from 'node:crypto'
import {join} from 'node:path'

// A waiting worker cannot intercept requests yet. Both documents have to be
// able to start a brand new Go worker before the old controller retires.
export async function offlineEngines(context,output,tabs,{cutNetwork=offline=>context.setOffline(offline)}={}){
  const input=JSON.parse(readFileSync(new URL('../../internal/sheetrules/testdata/profile.json',import.meta.url)))
  await cutNetwork(true)
  try {
    for(const [page,mode,prefix] of tabs){
      const base=new URL('/'+prefix+'/',page.url()).href
      assert.equal(await page.evaluate(()=>document.baseURI),base)
      const wasm=readFileSync(join(output,mode,prefix,'sheet.wasm'))
      const expected=createHash('sha256').update(wasm).digest('hex')
      const loaded=page.waitForResponse(base+'sheet.wasm',{timeout:15000})
      const [response,result]=await Promise.all([loaded,page.evaluate(async input=>{
        const bytes=await (await fetch('sheet.wasm',{cache:'no-store'})).arrayBuffer()
        const hash=await crypto.subtle.digest('SHA-256',bytes)
        const digest=Array.from(new Uint8Array(hash),n=>n.toString(16).padStart(2,'0')).join('')
        const worker=new Worker('sheet-worker.js')
        let timer
        try {
          const totals=await new Promise((resolve,reject)=>{
            timer=setTimeout(()=>reject(Error('Offline engine timeout')),15000)
            worker.onerror=()=>reject(Error('Offline engine load failed'))
            worker.onmessage=({data})=>data.error?reject(Error('Offline calculation failed')):resolve(JSON.parse(data.output))
            worker.postMessage({id:1,input:JSON.stringify(input)})
          })
          return {digest,version:totals.version,armor:totals.metrics.defense.total}
        } finally {clearTimeout(timer);worker.terminate()}
      },input)])
      assert.ok(response.fromServiceWorker(),mode+' used the network or HTTP cache')
      assert.deepEqual(result,{digest:expected,version:1,armor:18})
    }
  } finally {await cutNetwork(false)}
  console.log('Offline engine bytes and fresh worker verified for',tabs.map(([,mode])=>mode).join(' → '))
}

// Poll resolved values explicitly. A pending promise is not evidence that the install finished.
export async function waitForShell(page,phase,prefix){
  const deadline=Date.now()+45000
  let state
  do {
    state=await page.evaluate(async prefix=>{
      const reg=await navigator.serviceWorker.getRegistration()
      const owned=(await caches.keys()).filter(name=>name.startsWith('dndshare-shell-'))
      const cacheName='dndshare-shell-'+prefix
      return {registered:!!reg,active:navigator.serviceWorker.controller?.state,waiting:reg?.waiting?.state,
        caches:owned.length,installed:owned.includes(cacheName) && !!(await caches.match('/index.html',{cacheName}))}
    },prefix)
    if(phase==='retired' && !state.registered && !state.caches)return
    if(phase==='waiting' && state.waiting==='installed' && state.installed)return
    if(phase==='active' && state.active==='activated' && state.installed && state.caches===1)return
    await page.waitForTimeout(100)
  } while(Date.now()<deadline)
  assert.fail('Expected '+phase+' '+prefix+', got '+JSON.stringify(state))
}

export async function waitingRelease(page,prefix){
  await page.evaluate(async()=>{await (await navigator.serviceWorker.ready).update()})
  await waitForShell(page,'waiting',prefix)
}

// Opening another controlled page too soon can keep the previous controller alive.
export async function activateWaiting(context,prefix,leave){
  const workers=await Promise.all(context.serviceWorkers().map(async worker=>{
    try {return (await worker.evaluate(()=>self.bundle))===prefix ? worker : null}
    catch {return null}
  }))
  const worker=workers.find(Boolean)
  assert.ok(worker,'No waiting worker for '+prefix)
  const activated=worker.evaluate(async()=>{
    const deadline=Date.now()+30000
    while(Date.now()<deadline){
      if(!self.registration.waiting && self.registration.active?.state==='activated' &&
        (await caches.keys()).filter(k=>k.startsWith('dndshare-shell-')).length===1)return true
      await new Promise(resolve=>setTimeout(resolve,100))
    }
    return false
  })
  const [,ready]=await Promise.all([leave(),activated])
  assert.ok(ready,'Previous controller remained active')
}

// The preview origin can move back to a preceding Compose release as well as forward.
export async function rollbackEngines(browser,origin,output,current,rollback,switchTo){
  const context=await browser.newContext({locale:'ru-RU'})
  const errors=[]
  context.on('page',page=>page.on('pageerror',error=>errors.push(error.message)))
  try {
    switchTo('standalone')
    const first=await context.newPage()
    await first.goto(origin+'/#/char/hero?tab=weapons')
    await waitForShell(first,'active',current)
    switchTo('split')
    const second=await context.newPage()
    await second.goto(origin+'/#/handbook')
    await second.locator('#dnd-root canvas').first().waitFor({state:'visible'})
    await waitingRelease(second,rollback)
    await offlineEngines(context,output,[[first,'standalone',current],[second,'split',rollback]])
    await activateWaiting(context,rollback,()=>Promise.all([first.close(),second.close()]))
    const final=await context.newPage()
    await final.goto(origin+'/#/handbook')
    await waitForShell(final,'active',rollback)
    await offlineEngines(context,output,[[final,'split',rollback]])
    assert.deepEqual(errors,[])
  } finally {await context.close()}
}
