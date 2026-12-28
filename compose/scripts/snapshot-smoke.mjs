import assert from 'node:assert/strict'

// The release rehearsal also opens this panel against a snapshot recorded by Vue.
export async function snapshotSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const actor=url+'api/char/hero'
  const original=await (await page.request.get(actor)).json()
  const snapshots=[structuredClone(original.data),structuredClone(original.data)]
  snapshots[0].values.notes='Ключ у капитана'
  snapshots[0].values.hp.current=14
  const key='dndshare.characterSnapshots.v1.hero'
  await page.evaluate(async({key,snapshots})=>{
    localStorage.setItem(key,JSON.stringify(snapshots))
    await new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-local',1)
      open.onupgradeneeded=()=>open.result.createObjectStore('records')
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const write=db.transaction('records','readwrite')
        write.objectStore('records').put({payload:{auth:true,user:{id:7}},expiresAt:Date.now()+86400000},'identity')
        write.oncomplete=()=>{db.close();resolve()}
        write.onabort=()=>reject(write.error)
      }
    })
  },{key,snapshots})
  await page.route(actor+'/history**',route=>route.fulfill({json:{changes:[]}}))
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/hero?tab=history')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('snapshot-history',1900)
  async function tap(x,y){await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(540)}
  const start=requests.length
  await tap(302,242)
  await capture('snapshot-list')
  await tap(298,779)
  await capture('snapshot-compare')
  await tap(310,882)
  await capture('snapshot-confirm')
  await tap(149,527)
  assert.ok(requests.slice(start).every(r=>r.startsWith('GET ')))
  await tap(308,881)
  const posted=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===actor+'/snapshot-copy',{timeout:8500})
  await tap(254,527)
  const response=await posted
  assert.ok(response.ok())
  const fresh=await response.json()
  const copy=response.request().postDataJSON()
  assert.equal(copy.baseVersion,original.version)
  assert.ok(copy.clientActionId)
  assert.equal((await (await page.request.get(url+'api/char/'+fresh.uuid)).json()).publicVisible,false)
  assert.equal(copy.data.values.notes,'Ключ у капитана')
  assert.equal(copy.data.values.hp.current,14)
  assert.equal(copy.data.values.name,'Аделина · снимок')
  assert.ok(!('publicVisible' in copy))
  await page.waitForFunction(id=>location.hash==='#/char/'+id,fresh.uuid,{timeout:6500})
  assert.deepEqual(await (await page.request.get(actor)).json(),original)
  assert.equal(await page.evaluate(k=>localStorage.getItem(k),key),JSON.stringify(snapshots))
  assert.deepEqual(requests.slice(start).filter(r=>!r.startsWith('GET ')),['POST /char/hero/snapshot-copy'])
  await capture('snapshot-copy')
  const active=url+'api/char/concurrent'
  const state=async()=> (await (await page.request.get(active)).json())
  const baseline=await state()
  await page.route(active+'/history**',route=>route.fulfill({json:{changes:[]}}))
  await page.goto(url+'#/char/concurrent')
  await page.waitForTimeout(1700)
  await tap(171,51)
  await page.waitForTimeout(500)
  const saved=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===active+'/data',{timeout:8500})
  await tap(252,315)
  assert.ok((await saved).ok())
  const edited=await state()
  assert.equal(edited.data.values.hp.ds_success,1)
  await page.goto(url+'#/char/concurrent?tab=history')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1800)
  await tap(283,243)
  await capture('snapshot-local-list')
  await tap(270,778)
  await capture('snapshot-local-compare')
  await tap(305,881)
  const newCopy=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===active+'/snapshot-copy',{timeout:8500})
  await tap(257,524)
  const restored=(await newCopy).request().postDataJSON().data
  assert.deepEqual(restored.values.hp,baseline.data.values.hp)
  assert.deepEqual(await state(),edited)
}
