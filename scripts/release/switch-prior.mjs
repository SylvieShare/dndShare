import assert from 'node:assert/strict'
import {createHash} from 'node:crypto'
import {profileRecords,waitForSavedSheet} from '../../compose/scripts/profile-boundary-smoke.mjs'
import path from 'node:path'
import {waitForShell} from './switch-engines.mjs'
import {recoverySmoke} from '../../compose/scripts/recovery-smoke.mjs'

// A real release of Vue writes this row. The harness must never synthesize or fix it.
export async function recoverVueEdit(browser,origin,output,requests,selectClient,lostReply=false,{hero='hero',authenticate,afterCommit,beforeImport,afterRestore}={}) {
  assert.ok(['localhost','127.0.0.1'].includes(new URL(origin).hostname))
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:1280,height:800}})
  const errors=[]
  context.on('page',p=>p.on('pageerror',e=>errors.push(e.message)))
  await context.route(/^https:/,route=>route.abort())
  const actor=origin+'/api/char/'+hero
  const endpoint=actor+'/data'
  try {
    const owner=authenticate?await authenticate(context):7
    const prefix='journal:dndshare.document-pending.v1.character:'+owner+':'+hero+':queue:'
    selectClient('split')
    const vue=await context.newPage()
    if(beforeImport)await beforeImport.create(vue)
    await vue.goto(origin+'/char/'+hero+'?tab=journal')
    await vue.getByText('Проверить карту библиотеки',{exact:true}).first().waitFor({timeout:15000})
    await vue.waitForTimeout(1000)
    await vue.mouse.click(653,216)
    const editor=vue.locator('.desc-editor')
    await editor.waitFor({timeout:5000})
    const blocked=[]
    const note=lostReply?'committed note from Vue':'offline note from Vue'
    const receipts=[]
    await vue.route(endpoint,async route=>{
      const packet=route.request().postDataJSON()
      if(!packet.patches?.some(p=>p.path.join('.')==='values.notes' && p.value===note))return route.continue()
      blocked.push(packet)
      if(lostReply){
        const result=await route.fetch()
        assert.ok(result.ok())
        receipts.push(await result.json())
      }
      return route.abort('failed')
    })
    await editor.fill(note)
    await vue.mouse.click(815,172)
    await vue.waitForTimeout(1800)
    assert.ok(blocked.length>0)
    for (const packet of blocked) assert.deepEqual(packet,blocked[0])
    await vue.screenshot({path:path.join(output,'vue-pending-note.png')})
    if(beforeImport)await beforeImport.expire(vue)
    await vue.close()
    const before=await (await context.request.get(actor)).json()
    assert.equal(before.version,blocked[0].baseVersion+Number(lostReply))
    if(lostReply){
      assert.equal(before.data.values.notes,note)
      assert.ok(receipts.length>0)
      for(const row of receipts) {
        assert.equal(row.mutationId,blocked[0].mutationId)
        assert.equal(row.version,before.version)
        assert.deepEqual(row,receipts[0])
      }
    }else assert.notEqual(before.data.values.notes,note)
    const newer=afterCommit?await afterCommit(context,origin,before):null
    const historyReads=requests.filter(r=>r==='GET /char/'+hero+'/history').length
    selectClient(lostReply?'standalone':'primary')
    const next=await context.newPage()
    await next.goto(origin+'/#/account')
    await next.waitForSelector('canvas',{timeout:15000})
    const prior=await readVueQueue(next,prefix)
    assert.deepEqual(JSON.parse(prior.record).flight.packet,blocked[0])
    if(beforeImport)await beforeImport.rollback(next,prior)
    await recoverySmoke(next,origin+'/',async(name,delay=850)=>{
      await next.waitForTimeout(delay)
      await next.screenshot({path:path.join(output,'actual-'+name+'.png')})
    },requests,{...prior,lostReply,hero,onAccount:true,archived:!!beforeImport})
    const marker='account:'+owner+':recovery:completed:'+prior.key
    const saved=await profileRecords(next)
    assert.ok(saved.keys.includes(marker),'recovery must acknowledge this exact Vue queue')
    assert.ok(!saved.keys.includes('account:'+owner+':recovery:attempt:'+prior.key))
    const stamp=await next.evaluate(key=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-compose')
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const row=db.transaction('records').objectStore('records').get(key)
        row.onsuccess=()=>{db.close();resolve(row.result)}
        row.onerror=()=>reject(row.error)
      }
    }),marker)
    assert.equal(stamp,'sha256:'+createHash('sha256').update(prior.record).digest('hex'))
    const after=await (await context.request.get(actor)).json()
    assert.equal(after.data.values.notes,note)
    assert.equal(after.version,blocked[0].baseVersion+(newer?2:1))
    if(lostReply)assert.ok(requests.filter(r=>r==='GET /char/'+hero+'/history').length>historyReads)
    if(newer)assert.deepEqual(after.data,newer.data,'preserve the GM edit after the original receipt')
    if(beforeImport){
      await beforeImport.verify(next,prior,lostReply)
      assert.deepEqual(errors,[])
      return
    }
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
    await waitForShell(next,'retired')
    const replay=next.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH',{timeout:14000})
    await next.goto(origin+'/account')
    const replayed=await replay
    if(lostReply)assert.deepEqual(await replayed.json(),receipts[0])
    await next.waitForTimeout(1000)
    await next.screenshot({path:path.join(output,'vue-after-recovery.png')})
    assert.deepEqual(replays,[{status:200,packet:blocked[0]}])
    const rolledBack=await (await context.request.get(actor)).json()
    assert.equal(rolledBack.version,after.version)
    assert.equal(rolledBack.data.values.notes,note)
    await next.waitForFunction(prefix=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-local',1)
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records','readonly')
        const entries=tx.objectStore('records').count(IDBKeyRange.bound(prefix,prefix+String.fromCharCode(65535)))
        tx.oncomplete=()=>{db.close();resolve(entries.result===0)}
        tx.onabort=()=>reject(tx.error)
      }
    }),prefix,{timeout:6500,polling:300})
    // Re-enter without the Vue bundle. Reopening an acknowledged job cannot
    // cause an automatic write, even if the Vue editor cleared its source.
    const writes=requests.filter(r=>r.startsWith('PATCH ')).length
    selectClient('standalone')
    await next.goto(origin+'/char/'+hero+'?tab=journal')
    await next.waitForSelector('#dnd-root canvas',{timeout:20000})
    const restored=await waitForSavedSheet(next,owner,hero,after.version,0)
    assert.equal(restored.draft.sending,null)
    await next.waitForTimeout(1300)
    await next.screenshot({path:path.join(output,'standalone-after-rollback.png')})
    assert.equal(await next.locator('#app').count(),0)
    assert.equal(requests.filter(r=>r.startsWith('PATCH ')).length,writes)
    assert.deepEqual(await (await context.request.get(actor)).json(),after)
    assert.deepEqual(errors,[])
    console.log('Recovered the Vue note, confirmed its original receipt after rollback and cleared the old queue without a second write')
    if(afterRestore){
      await afterRestore(next,owner,after)
      assert.deepEqual(errors,[])
    }
  } catch(error) {
    for(const [index,tab] of context.pages().entries()) {
      if(!tab.isClosed())await tab.screenshot({path:path.join(output,'handoff-failure-'+index+'.png'),timeout:4500}).catch(()=>{})
    }
    throw error
  } finally {await context.close()}
}

export function readVueQueue(page,prefix){
  return page.evaluate(prefix=>new Promise((resolve,reject)=>{
    const open=indexedDB.open('dndshare-local',1)
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const tx=db.transaction('records','readonly')
      const store=tx.objectStore('records')
      const range=IDBKeyRange.bound(prefix,prefix+String.fromCharCode(65535))
      const keys=store.getAllKeys(range), values=store.getAll(range)
      tx.oncomplete=()=>{
        db.close()
        if(keys.result.length!==1){reject(Error('Expected one real pending Vue edit'));return}
        resolve({key:keys.result[0],record:values.result[0]})
      }
      tx.onabort=()=>reject(tx.error)
    }
  }),prefix)
}
