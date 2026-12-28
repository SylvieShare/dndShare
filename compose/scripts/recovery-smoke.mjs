import assert from 'node:assert/strict'

// Use the same IndexedDB key and value encoding as platform/journalBuffer.js.
export async function seedPriorQueue(page) {
  return page.evaluate(async () => {
    const input=await (await fetch('/api/char/hero')).json()
    const old='journal:dndshare.document-pending.v1.'
    const key=old+'character:7:hero:queue:fixture'
    const patch={op:'set',path:['values','notes'],value:'test legacy note'}
    const group={patches:[patch],metadata:{}}
    const record=JSON.stringify({version:input.version,base:input.data,queue:[],
      flight:{groups:[group],packet:{baseVersion:input.version,mutationId:'11111111-2222-4333-8444-555555555555',
        patches:[patch],metadata:[{}]}}})
    await new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-local',1)
      open.onupgradeneeded=()=>open.result.createObjectStore('records')
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const write=db.transaction('records','readwrite')
        const store=write.objectStore('records')
        store.put(record,key)
        store.put(record,old+'character:72:other:queue:foreign')
        store.put('not a document','identity')
        write.oncomplete=()=>{db.close();resolve()}
        write.onabort=()=>reject(write.error)
      }
    })
    return {key,record}
  })
}

export async function recoverySmoke(page,url,capture,requests,prior) {
  assert.ok(['127.0.0.1','localhost'].includes(new URL(url).hostname))
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/account')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1400)
  const {key,record}=prior ?? await seedPriorQueue(page)
  const start=requests.length
  await capture('recovery-account')
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(420)
  }
  await tap(350,112)
  await capture('recovery-tools')
  await tap(260,215)
  await capture('recovery-list')
  await tap(147,526)
  await capture('recovery-confirm')
  await tap(120,563)
  assert.ok(!requests.slice(start).some(r=>r.startsWith('PATCH ')))
  await tap(147,526)
  const request=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===url+'api/char/hero/data',{timeout:8500})
  await tap(235,567)
  const response=await request
  assert.ok(response.ok())
  assert.deepEqual(response.request().postDataJSON(),JSON.parse(record).flight.packet)
  await capture('recovery-saved')
  const original=await page.evaluate(key=>new Promise((resolve,reject)=>{
    const open=indexedDB.open('dndshare-local',1)
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const get=db.transaction('records').objectStore('records').get(key)
      get.onsuccess=()=>{db.close();resolve(get.result)}
      get.onerror=()=>reject(get.error)
    }
  }),key)
  assert.equal(original,record)
  const sent=requests.slice(start).filter(r=>r.startsWith('PATCH '))
  assert.deepEqual(sent,['PATCH /char/hero/data'])
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1500)
}
