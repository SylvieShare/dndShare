import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'
import {primaryActionY} from './canvas-actions.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

// Vue's useRedCommands.js writes the object itself under an actor-scoped key,
// outside the journal namespace. Do not initialize any Compose action slots.
export async function redRollRecovery(page,url,capture,hero,original,receipt,fromVue=false,expectedStatus=200){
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
  const read=(database,key)=>page.evaluate(([database,key])=>new Promise((resolve,reject)=>{
    const open=indexedDB.open(database)
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const tx=db.transaction('records')
      const row=tx.objectStore('records').get(key)
      tx.oncomplete=()=>{db.close();resolve(row.result)}
      tx.onabort=()=>reject(tx.error)
    }
  }),[database,key])
  const readOriginal=()=>read('dndshare-local',key)
  const saved=await readOriginal()
  assert.deepEqual(saved,original)
  const stamp='sha256:'+createHash('sha256').update(JSON.stringify(saved)).digest('hex')
  const marker='account:'+owner+':recovery:completed:'+key
  const readStamp=()=>read('dndshare-compose',marker)
  const previous=await readStamp()
  assert.notEqual(previous,stamp)
  const sent=[]
  const observe=req=>{if(req.url()===endpoint)sent.push(req.postDataJSON())}
  page.on('request',observe)
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:40});await page.waitForTimeout(550)}
  async function openList(first=false){
    await tap(350,112)
    if(first)await capture('prior-roll-tools')
    // A cold browser can still be showing the loading placeholders. Wait
    // for the permission-checked actor lookup on both visits.
    const actor=page.waitForResponse(r=>r.url()===url+'api/char/'+hero && r.ok(),{timeout:15000})
    const [response]=await Promise.all([actor,tap(260,215)])
    await response.finished()
    await page.waitForTimeout(300)
  }
  await openList(true)
  await capture('prior-roll-list')
  assert.equal(sent.length,0)
  await tap(144,557)
  await capture('prior-roll-confirm')
  const buttonY=await primaryActionY(page,240,535,735)
  await tap(118,buttonY)
  assert.equal(await readStamp(),previous)
  assert.equal(sent.length,0)
  await tap(144,557)
  const delivery=expectedStatus===0
    ?page.waitForEvent('requestfailed',{predicate:r=>r.url()===endpoint,timeout:10000})
    :page.waitForResponse(endpoint,{timeout:10000})
  const [response]=await Promise.all([delivery,tap(235,buttonY)])
  if(expectedStatus!==0)assert.equal(response.status(),expectedStatus)
  const received=expectedStatus===0?null:await response.json()
  if(expectedStatus!==200)await page.waitForTimeout(900)
  if(receipt)assert.deepEqual(received,receipt)
  await capture(expectedStatus===200?'prior-roll-receipt':'prior-roll-rejected')
  const expectedStamp=expectedStatus===200?stamp:previous
  for(let n=0;n<40 && await readStamp()!==expectedStamp;n++)await page.waitForTimeout(100)
  assert.equal(await readStamp(),expectedStamp)
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await openList()
  await capture('prior-roll-reopened')
  page.off('request',observe)
  assert.equal(await readStamp(),expectedStamp)
  assert.deepEqual(sent,[original])
  assert.deepEqual(await readOriginal(),original)
  console.log('Verified explicit confirmation, marker and unchanged source',expectedStatus)
  return received
}

export async function fixtureRedRoll(page,url,capture){
  const hero='63000000-0000-4000-8000-000000000001'
  const packet={actionId:'63000000-0000-4000-8000-000000000002',version:7,kind:'manufacture-medicine',title:'Изготовить препарат',entryUid:'pharma-speedheal',
    sessionUuid:'62000000-0000-4000-8000-000000000010',luck:1}
  const receipt={version:8,eventId:19,roll:{total:16,dice:[7],title:packet.title,luckSpent:1,expression:'1d10 + 9',success:true,effect:'Изготовлено 3 дозы.'}}
  await page.route(url+'api/char/'+hero,route=>route.fulfill({json:{data:{system:'cyberpunk-red',values:{identity:{handle:'Астра'}}}}}))
  await page.route(url+'api/char/'+hero+'/history?before=1',route=>route.fulfill({json:{changes:[]}}))
  const owner=(await profileRecords(page)).profile.user.id
  const name='dndshare.document-pending.v1.character:'+owner+':'+hero
  const canEdit=()=>page.evaluate(name=>navigator.locks.request(name,{ifAvailable:true},lock=>!!lock),name)
  assert.equal(await canEdit(),true)
  const probes=[]
  await page.route(url+'api/char/'+hero+'/red-roll',async route=>{
    probes.push(await canEdit())
    if(probes.length===1)return route.abort('failed')
    await route.fulfill({json:receipt})
  })
  const interrupted=async label=>{
    await capture('interrupted-'+label)
    if(label!=='prior-roll-confirm')return
    for(const [width,height] of [[834,1112],[1440,900],[390,915]]){
      await page.setViewportSize({width,height})
      await capture('interrupted-'+label+'-'+width)
      assert.equal(probes.length,0)
    }
  }
  await redRollRecovery(page,url,interrupted,hero,packet,null,false,0)
  assert.equal(await canEdit(),true)
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await redRollRecovery(page,url,capture,hero,packet,receipt,true)
  assert.deepEqual(probes,[false,false])
  assert.equal(await canEdit(),true)
}
