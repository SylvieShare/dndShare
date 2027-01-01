import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {once} from 'node:events'
import {createServer} from 'node:http'
import {test} from 'node:test'
import {chromium,firefox,webkit} from 'playwright'

// Exercise the actual JsFun against real IndexedDB in fresh origins. The
// standalone browser and PostgreSQL runs separately cover compiled Kotlin.
const source=readFileSync(new URL('../shared/src/wasmJsMain/kotlin/ru/dndshare/preview/BrowserRecords.kt',import.meta.url),'utf8')
const factory=source.match(/@JsFun\("""([\s\S]*?)"""\)\s*private external fun createRecordStore/)[1]

for(const [name,engine] of Object.entries({chromium,firefox,webkit})){
  test(name+' reuses one connection while transactions keep their own guards', {timeout:45000}, async()=>{
    const server=createServer((req,res)=>{
      res.writeHead(200,{'Content-Type':'text/html'})
      res.end('<!doctype html><title>Records</title>')
    })
    server.listen(0,'127.0.0.1')
    await once(server,'listening')
    let browser
    try{
      browser=await engine.launch(name==='chromium'?{executablePath:process.env.DND_TEST_CHROMIUM||undefined}:{})
      const context=await browser.newContext()
      const a=await context.newPage(),b=await context.newPage()
      for(const page of [a,b]){
        await page.goto('http://127.0.0.1:'+server.address().port)
        await page.addScriptTag({content:'window.createRecords=('+factory+')'})
        await page.evaluate(()=>{
          const open=indexedDB.open.bind(indexedDB)
          window.openCount=0
          window.startCount=0
          indexedDB.open=(...args)=>{
            openCount++
            if(window.failOnce){
              window.failOnce=false
              throw new DOMException('unavailable','InvalidStateError')
            }
            const request=open(...args)
            request.addEventListener('success',()=>{
              const db=request.result
              window.connection=db
              const begin=db.transaction.bind(db)
              db.transaction=(...args)=>{
                const tx=begin(...args)
                startCount++
                window.lastMode=tx.mode
                if(window.abortOnce){
                  window.abortOnce=false
                  queueMicrotask(()=>tx.abort())
                }
                return tx
              }
            })
            return request
          }
          window.store=createRecords()
          window.read=key=>store('read',key,null,null,null,null,null,null)
          window.write=(key,before,after)=>store('write',key,before,after,null,null,null,null)
        })
      }
      const cold=await a.evaluate(async()=>{
        const result=await Promise.all(Array.from({length:24},()=>read('profile')))
        return [openCount,startCount,result.every(x=>x==='null')]
      })
      assert.deepEqual(cold,[1,24,true])
      assert.equal(await a.evaluate(()=>write('profile',null,'owner')),'"ok"')
      const winners=await Promise.all([a,b].map((page,n)=>page.evaluate(n=>write('sheet',null,String(n)),n)))
      assert.equal(winners.filter(x=>x==='"ok"').length,1)
      const prior=await a.evaluate(async()=>JSON.parse(await read('sheet')))
      assert.equal(await b.evaluate(()=>write('profile','owner','guest')),'"ok"')
      const guarded=await a.evaluate(async prior=>{
        const result=await store('write','sheet',prior,'wrong','queue',null,'edit',JSON.stringify({profile:'owner'}))
        const pair=await store('read','sheet',null,null,'profile',null,null,null)
        return [result,JSON.parse(pair),await read('queue'),openCount]
      },prior)
      assert.deepEqual(guarded,['null',[prior,'guest'],'null',1])
      assert.deepEqual(await a.evaluate(async()=>{
        const key='account:guest:sheet'
        await write(key,null,'private')
        await store('prune','account:guest:','owner',null,null,null,null,null)
        const retained=await read(key)
        await store('prune','account:guest:','guest',null,null,null,null,null)
        return [retained,await read(key)]
      }),['"private"','null'])
      const abort=await a.evaluate(async prior=>{
        const before=startCount
        window.abortOnce=true
        const result=await write('sheet',prior,'discard')
        return [result,startCount-before,JSON.parse(await read('sheet'))]
      },prior)
      assert.deepEqual(abort,['error',1,prior])
      assert.deepEqual(await a.evaluate(async()=>{
        await store('keys','s',null,null,null,null,null,null)
        const mode=lastMode
        connection.close()
        const value=await read('profile')
        return [mode,openCount,value]
      }),['readonly',2,'"guest"'])
      assert.deepEqual(await b.evaluate(async()=>{
        window.dispatchEvent(new Event('pagehide'))
        window.failOnce=true
        const rejected=await read('profile')
        const pending=write('pending',null,'kept')
        window.dispatchEvent(new Event('pagehide'))
        return [rejected,await pending,await read('pending'),openCount]
      }),['error','"ok"','"kept"',4])
      // A third client must be able to upgrade without waiting for either tab.
      // Abort the upgrade to check that both connections can reopen version 1.
      const upgrade=await a.evaluate(()=>new Promise(resolve=>{
        const request=indexedDB.open('dndshare-compose',2)
        request.onblocked=()=>resolve('blocked')
        request.onupgradeneeded=()=>request.transaction.abort()
        request.onerror=()=>resolve(request.error.name)
      }))
      assert.equal(upgrade,'AbortError')
      for(const page of [a,b])assert.equal(await page.evaluate(()=>read('pending')),'"kept"')
    }finally{
      await browser?.close()
      server.closeAllConnections()
      server.close()
    }
  })
}
