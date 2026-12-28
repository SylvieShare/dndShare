import assert from 'node:assert/strict'
import {createHash} from 'node:crypto'
import {recoverySmoke,seedPriorQueue} from './recovery-smoke.mjs'

export async function recoveryLockSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/account')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1400)
  const prior=await seedPriorQueue(page)
  const name=prior.key.slice('journal:'.length)
  const peer=await page.context().newPage()
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(480)}
  try {
    await peer.route(url+'other-editor',r=>r.fulfill({contentType:'text/html',body:'<title>editor</title>'}))
    await peer.goto(url+'other-editor')
    await tap(350,112)
    await tap(260,215)
    await tap(147,526)
    await capture('recovery-before-lock',300)
    // An old editor opens between preview and confirmation.
    await peer.evaluate(name=>new Promise((resolve,reject)=>{
      navigator.locks.request(name,{ifAvailable:true},lock=>{
        if(!lock){reject(Error('unexpected existing lock'));return}
        return new Promise(release=>{window.releaseEditor=release;resolve()})
      }).catch(reject)
    }),name)
    const start=requests.length
    await tap(235,567)
    await capture('recovery-locked')
    assert.ok(!requests.slice(start).some(r=>r.startsWith('PATCH ')||r==='GET /char/hero'))
    await peer.evaluate(()=>window.releaseEditor())
    await peer.waitForFunction(async name=>!(await navigator.locks.query()).held.some(l=>l.name===name),name)
    const probes=[]
    await page.route(url+'api/char/hero/data',async route=>{
      if(route.request().method()==='PATCH'){
        probes.push(await peer.evaluate(name=>navigator.locks.request(name,{ifAvailable:true},lock=>!!lock),name))
      }
      await route.continue()
    })
    await recoverySmoke(page,url,capture,requests,prior)
    assert.deepEqual(probes,[false])
    assert.equal(await peer.evaluate(name=>navigator.locks.request(name,{ifAvailable:true},lock=>!!lock),name),true)
    const receipt=await peer.evaluate(key=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-compose',1)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records')
        const store=tx.objectStore('records')
        const done=store.get('account:7:recovery:completed:'+key)
        const pending=store.get('account:7:recovery:attempt:'+key)
        tx.oncomplete=()=>{db.close();resolve([done.result,pending.result??null])}
        tx.onabort=()=>reject(tx.error)
      }
      open.onerror=()=>reject(open.error)
    }),prior.key)
    assert.deepEqual(receipt,['sha256:'+createHash('sha256').update(prior.record).digest('hex'),null])
    // The old application can reuse a key with a different change and the same base version.
    await peer.evaluate(({key,record})=>new Promise((resolve,reject)=>{
      const old=JSON.parse(record)
      const group=old.flight.groups[0]
      group.patches[0].value='another legacy note'
      const open=indexedDB.open('dndshare-local',1)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records','readwrite')
        tx.objectStore('records').put(JSON.stringify({version:old.version,base:old.base,queue:[group]}),key)
        tx.oncomplete=()=>{db.close();resolve()}
        tx.onabort=()=>reject(tx.error)
      }
      open.onerror=()=>reject(open.error)
    }),prior)
    await tap(350,112)
    await tap(260,215)
    await capture('recovery-replaced')
    await tap(147,526)
    const check=page.waitForResponse(r=>r.request().method()==='GET'&&r.url()===url+'api/char/hero',{timeout:5500})
    await tap(235,567)
    assert.ok((await check).ok())
    await capture('recovery-replaced-conflict')
    assert.deepEqual(probes,[false])
    assert.equal(requests.slice(start).filter(r=>r==='PATCH /char/hero/data').length,1)
    assert.equal(await peer.evaluate(name=>navigator.locks.request(name,{ifAvailable:true},lock=>!!lock),name),true)
  } finally {await peer.close()}
}
