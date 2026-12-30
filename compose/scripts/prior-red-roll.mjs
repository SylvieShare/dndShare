import assert from 'node:assert/strict'
import {profileRecords} from './profile-boundary-smoke.mjs'

// Vue's useRedCommands.js writes the object itself under an actor-scoped key,
// outside the journal namespace. Do not initialize any Compose action slots.
export async function redRollRecovery(page,url,capture,hero,original,receipt,fromVue=false){
  assert.match(url,/^http:\/\/127\.0\.0\.1:\d+\/$/)
  const endpoint=url+'api/char/'+hero+'/red-roll'
  const {profile}=await profileRecords(page)
  const owner=profile.user.id
  const key='account:'+owner+':red-roll:'+hero
  if(!fromVue)await page.evaluate(({key,original})=>new Promise((resolve,reject)=>{
    const open=indexedDB.open('dndshare-local',1)
    open.onupgradeneeded=()=>open.result.createObjectStore('records')
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const tx=db.transaction('records','readwrite')
      tx.objectStore('records').put(original,key)
      tx.oncomplete=()=>{db.close();resolve()}
      tx.onabort=()=>reject(tx.error)
    }
  }),{key,original})
  const readOriginal=()=>page.evaluate(key=>new Promise((resolve,reject)=>{
    const open=indexedDB.open('dndshare-local',1)
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const tx=db.transaction('records')
      const row=tx.objectStore('records').get(key)
      tx.oncomplete=()=>{db.close();resolve(row.result)}
      tx.onabort=()=>reject(tx.error)
    }
  }),key)
  assert.deepEqual(await readOriginal(),original)
  const sent=[]
  page.on('request',req=>{if(req.url()===endpoint)sent.push(req.postDataJSON())})
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:40});await page.waitForTimeout(550)}
  await tap(350,112)
  await capture('prior-roll-tools')
  await tap(260,215)
  await capture('prior-roll-list')
  assert.equal(sent.length,0)
  await tap(144,557)
  await capture('prior-roll-confirm')
  await tap(118,598)
  assert.equal(sent.length,0)
  await tap(144,557)
  const [response]=await Promise.all([page.waitForResponse(endpoint,{timeout:10000}),tap(235,598)])
  assert.equal(response.status(),200)
  const received=await response.json()
  if(receipt)assert.deepEqual(received,receipt)
  await capture('prior-roll-receipt')
  const marker='account:'+owner+':recovery:completed:'+key
  for(let n=0;n<40 && !(await profileRecords(page)).keys.includes(marker);n++)await page.waitForTimeout(100)
  assert.ok((await profileRecords(page)).keys.includes(marker))
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await tap(350,112)
  await tap(260,215)
  await capture('prior-roll-reopened')
  assert.deepEqual(sent,[original])
  assert.deepEqual(await readOriginal(),original)
  console.log('Verified explicit confirmation, durable marker and unchanged source')
  return received
}

export async function fixtureRedRoll(page,url,capture){
  const hero='63000000-0000-4000-8000-000000000001'
  const packet={actionId:'63000000-0000-4000-8000-000000000002',version:7,kind:'initiative',title:'Инициатива',
    sessionUuid:'62000000-0000-4000-8000-000000000010',luck:1}
  const receipt={version:8,eventId:19,roll:{total:16,dice:[7],title:'Инициатива',luckSpent:1,expression:'1d10 + 9'}}
  await page.route(url+'api/char/'+hero,route=>route.fulfill({json:{data:{system:'cyberpunk-red',values:{identity:{handle:'Астра'}}}}}))
  await page.route(url+'api/char/'+hero+'/history?before=1',route=>route.fulfill({json:{changes:[]}}))
  const owner=(await profileRecords(page)).profile.user.id
  const name='dndshare.document-pending.v1.character:'+owner+':'+hero
  const canEdit=()=>page.evaluate(name=>navigator.locks.request(name,{ifAvailable:true},lock=>!!lock),name)
  assert.equal(await canEdit(),true)
  const probes=[]
  await page.route(url+'api/char/'+hero+'/red-roll',async route=>{
    probes.push(await canEdit())
    await route.fulfill({json:receipt})
  })
  await redRollRecovery(page,url,capture,hero,packet,receipt)
  assert.deepEqual(probes,[false])
  assert.equal(await canEdit(),true)
}
