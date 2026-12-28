import assert from 'node:assert/strict'
import path from 'node:path'
import {recoverySmoke} from '../../compose/scripts/recovery-smoke.mjs'

// A real release of Vue writes this row. The harness must never synthesize or fix it.
export async function recoverVueEdit(browser,origin,output,requests,selectClient) {
  assert.equal(new URL(origin).hostname,'localhost')
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:1280,height:800}})
  const errors=[]
  context.on('page',p=>p.on('pageerror',e=>errors.push(e.message)))
  await context.route(/^https:/,route=>route.abort())
  const endpoint=origin+'/api/char/hero/data'
  try {
    const vue=await context.newPage()
    await vue.goto(origin+'/char/hero?tab=journal')
    await vue.getByText('Проверить карту библиотеки',{exact:true}).first().waitFor({timeout:15000})
    await vue.waitForTimeout(1000)
    await vue.mouse.click(653,216)
    const editor=vue.locator('.desc-editor')
    await editor.waitFor({timeout:5000})
    const blocked=[]
    const note='offline note from Vue'
    await vue.route(endpoint,route=>{
      const packet=route.request().postDataJSON()
      if(!packet.patches?.some(p=>p.path.join('.')==='values.notes' && p.value===note))return route.continue()
      blocked.push(packet)
      return route.abort('failed')
    })
    await editor.fill(note)
    await vue.mouse.click(815,172)
    await vue.waitForTimeout(1800)
    assert.ok(blocked.length>0)
    for (const packet of blocked) assert.deepEqual(packet,blocked[0])
    await vue.screenshot({path:path.join(output,'vue-pending-note.png')})
    await vue.close()
    const before=await (await context.request.get(origin+'/api/char/hero')).json()
    assert.equal(before.version,blocked[0].baseVersion)
    assert.notEqual(before.data.values.notes,note)
    selectClient('primary')
    const next=await context.newPage()
    await next.goto(origin+'/#/account')
    await next.waitForSelector('canvas',{timeout:15000})
    const prior=await next.evaluate(()=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-local',1)
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records','readonly')
        const store=tx.objectStore('records')
        const prefix='journal:dndshare.document-pending.v1.character:7:hero:queue:'
        const range=IDBKeyRange.bound(prefix,prefix+String.fromCharCode(65535))
        const keys=store.getAllKeys(range), values=store.getAll(range)
        tx.oncomplete=()=>{
          db.close()
          if(keys.result.length!==1){reject(Error('Expected one real pending Vue edit'));return}
          resolve({key:keys.result[0],record:values.result[0]})
        }
        tx.onabort=()=>reject(tx.error)
      }
    }))
    assert.deepEqual(JSON.parse(prior.record).flight.packet,blocked[0])
    await recoverySmoke(next,origin+'/',async(name,delay=850)=>{
      await next.waitForTimeout(delay)
      await next.screenshot({path:path.join(output,'actual-'+name+'.png')})
    },requests,prior)
    const after=await (await context.request.get(origin+'/api/char/hero')).json()
    assert.equal(after.data.values.notes,note)
    assert.equal(after.version,before.version+1)
    // Vue still owns its journal after rollback. Its original mutation must resolve
    // to the same receipt when that editor resumes the pending request.
    const replays=[]
    next.on('response',response=>{
      if(response.url()===endpoint && response.request().method()==='PATCH'){
        replays.push({status:response.status(),packet:response.request().postDataJSON()})
      }
    })
    await next.waitForFunction(()=>navigator.serviceWorker.controller!==null,null,{timeout:45000})
    selectClient('split')
    await next.evaluate(async()=>{await (await navigator.serviceWorker.ready).update()})
    await next.waitForFunction(async()=>!(await navigator.serviceWorker.getRegistration()),null,{timeout:15000})
    const replay=next.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:14000})
    await next.goto(origin+'/account')
    await replay
    await next.waitForTimeout(1000)
    await next.screenshot({path:path.join(output,'vue-after-recovery.png')})
    assert.deepEqual(replays,[{status:200,packet:blocked[0]}])
    const rolledBack=await (await context.request.get(origin+'/api/char/hero')).json()
    assert.equal(rolledBack.version,after.version)
    assert.equal(rolledBack.data.values.notes,note)
    await next.waitForFunction(()=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-local',1)
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records','readonly')
        const prefix='journal:dndshare.document-pending.v1.character:7:hero:queue:'
        const entries=tx.objectStore('records').count(IDBKeyRange.bound(prefix,prefix+String.fromCharCode(65535)))
        tx.oncomplete=()=>{db.close();resolve(entries.result===0)}
        tx.onabort=()=>reject(tx.error)
      }
    }),null,{timeout:6500,polling:300})
    assert.deepEqual(errors,[])
    console.log('Recovered the Vue note, confirmed its original receipt after rollback and cleared the old queue without a second write')
  } finally {await context.close()}
}
