import assert from 'node:assert/strict'
import {join} from 'node:path'

// A shared browser profile, two independent Compose runtimes and an isolated fixture API.
export async function profileBoundarySmoke(page,url,capture,requests,output) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/'
  const context=page.context()
  const records=async target=>target.evaluate(async()=>{
    const db=await new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-compose')
      open.onsuccess=()=>resolve(open.result)
      open.onerror=()=>reject(open.error)
    })
    try {
      return await new Promise((resolve,reject)=>{
        const tx=db.transaction('records')
        const store=tx.objectStore('records')
        const keys=store.getAllKeys()
        const profile=store.get('profile')
        const a=store.get('account:7:chars')
        const b=store.get('account:9:chars')
        tx.oncomplete=()=>resolve({keys:keys.result,profile:JSON.parse(profile.result??'null'),
          a:JSON.parse(a.result??'null'),b:JSON.parse(b.result??'null')})
        tx.onabort=()=>reject(tx.error)
      })
    } finally {db.close()}
  })
  const start=requests.length
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/chars')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('profile-first',1900)
  const saved=await records(page)
  assert.equal(saved.profile.user.id,7)
  assert.ok(saved.a.chars.length>0 && saved.a.chars.every(row=>row.userId===7))
  const production=!process.argv.includes('--dev')
  if(production)await page.waitForFunction(()=>!!navigator.serviceWorker.controller,null,{timeout:15000})
  const card={x:116,y:120,width:188,height:78}
  const ownerCard=await page.screenshot({clip:card})
  const offline=route=>route.abort('internetdisconnected')
  await page.route(root+'**',offline)
  if(production)await context.setOffline(true)
  try {
    await page.reload()
    await page.waitForSelector('canvas')
    await capture('profile-offline',1750)
    // The retry row adds 48 dp. Compare the actual name and class, not only the cache record.
    const shown=await page.screenshot({clip:{...card,y:card.y+48}})
    assert.ok(shown.equals(ownerCard),'The offline card differs from the original owner card')
  } finally { if(production)await context.setOffline(false) }
  assert.deepEqual((await records(page)).a,saved.a)
  assert.ok(await page.evaluate(()=>performance.getEntriesByType('resource').some(r=>r.name.endsWith('/api/chars'))))
  const peer=await context.newPage()
  const errors=[]
  peer.on('pageerror',e=>errors.push(e.message))
  try {
    await peer.setViewportSize({width:390,height:915})
    const user={...saved.profile.user,id:9,login:'Другой игрок',roles:[]}
    const other={...saved.a.chars[0],userId:9,uuid:'second',id:900,data:{values:{name:'Новый герой'}}}
    await peer.route(root+'user/checkAuth',r=>r.fulfill({json:{auth:true,user}}))
    await peer.route(root+'chars',r=>r.fulfill({json:{chars:[other],sessionsByChar:{}}}))
    const revoked=page.waitForRequest(r=>r.url()===root+'sources',{timeout:9500})
    await peer.goto(url+'#/chars')
    await revoked
    await peer.waitForSelector('canvas')
    await capture('profile-revoked',1500)
    const clearArea={x:22,y:618,width:346,height:240}
    const expectedBackground=await page.screenshot({clip:clearArea})
    await peer.screenshot({path:join(output,'profile-second.png')})
    assert.ok((await peer.screenshot({clip:clearArea})).equals(expectedBackground),
      'Unexpected sign-in panel or private cards in the empty area of the second account')
    assert.ok(!(await page.screenshot({clip:{...card,y:card.y+48}})).equals(ownerCard))
    const changed=await records(peer)
    assert.equal(changed.profile.user.id,9)
    assert.ok(!changed.keys.some(k=>k.startsWith('account:7:')))
    assert.equal(changed.a,null)
    assert.deepEqual(changed.b.chars.map(row=>row.uuid),['second'])
    assert.deepEqual(errors,[])
    assert.ok(!requests.slice(start).some(call=>!call.startsWith('GET ')))
  } finally { await peer.close() }
}
