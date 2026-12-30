import assert from 'node:assert/strict'
import {join} from 'node:path'

// A shared browser profile, two independent Compose runtimes and an isolated fixture API.
export async function profileBoundarySmoke(page,url,capture,requests,output) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/'
  const context=page.context()
  const start=requests.length
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/chars')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('profile-first',1900)
  const saved=await profileRecords(page)
  assert.equal(saved.profile.user.id,7)
  assert.ok(saved.a.chars.length>0 && saved.a.chars.every(row=>row.userId===7))
  if(process.argv.includes('--edition-race')){
    assert.ok(process.argv.includes('--dev'))
    await page.setViewportSize({width:1280,height:940})
    await capture('edition-owner',1000)
    await page.mouse.click(100,164)
    await capture('edition-picker',900)
    await editionRace(page,url,capture,requests,saved)
    return
  }
  const production=!process.argv.includes('--dev')
  if(production)await page.waitForFunction(()=>!!navigator.serviceWorker.controller,null,{timeout:15000})
  const card={x:116,y:120,width:188,height:78}
  const ownerCard=await page.screenshot({clip:card})
  // A warm browser still owns private cards locally. Stall the identity response and
  // prove neither those cards nor a private request can race ahead of verification.
  const path=root+'user/checkAuth'
  const gate=Promise.withResolvers()
  const calls=[]
  const track=r=>{if(r.url().startsWith(root))calls.push(new URL(r.url()).pathname)}
  const hold=async route=>{await gate.promise;await route.continue()}
  page.on('request',track)
  await page.route(path,hold)
  try {
    const checking=page.waitForRequest(path,{timeout:10000})
    await page.reload({waitUntil:'domcontentloaded'})
    await checking
    await page.waitForSelector('canvas')
    await capture('profile-checking',600)
    assert.ok(!(await page.screenshot({clip:card})).equals(ownerCard),'Cached cards visible before authentication')
    assert.deepEqual(calls.filter(p=>['/api/chars','/api/sources'].includes(p)),[])
    const loaded=page.waitForResponse(r=>r.url()===root+'chars'&&r.ok(),{timeout:10000})
    gate.resolve()
    await loaded
    await capture('profile-ready',900)
    assert.ok((await page.screenshot({clip:card})).equals(ownerCard),'Verified owner card did not return')
    for(const endpoint of ['/api/user/checkAuth','/api/chars','/api/sources'])
      assert.equal(calls.filter(p=>p===endpoint).length,1,endpoint+' should load exactly once')
  }finally{
    gate.resolve()
    await page.unroute(path,hold)
    page.off('request',track)
  }
  // Character cards must not fetch the complete RED rules in order to name the roles.
  const roleFile='**/files/red.json'
  const requested=[]
  const blockRules=route=>{
    requested.push(route.request().url())
    return route.abort('internetdisconnected')
  }
  if(!production)await page.route(roleFile,blockRules)
  const probes=[]
  const offline=route=>{
    probes.push(new URL(route.request().url()).pathname)
    return route.abort('internetdisconnected')
  }
  await page.route(root+'**',offline)
  if(production)await context.setOffline(true)
  try {
    await page.reload()
    await page.waitForSelector('canvas')
    await capture('profile-offline',1750)
    // The retry row adds 48 dp. Compare the actual name and class, not only the cache record.
    const shown=await page.screenshot({clip:{...card,y:card.y+48}})
    assert.ok(shown.equals(ownerCard),'The offline card differs from the original owner card')
    assert.deepEqual(requested,[])
    assert.deepEqual(probes,['/api/user/checkAuth'],'only owner verification may run before reconnect')
  } finally {
    if(production)await context.setOffline(false)
    else await page.unroute(roleFile,blockRules)
  }
  assert.deepEqual((await profileRecords(page)).a,saved.a)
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
    const changed=await profileRecords(peer)
    assert.equal(changed.profile.user.id,9)
    assert.ok(!changed.keys.some(k=>k.startsWith('account:7:')))
    assert.equal(changed.a,null)
    assert.deepEqual(changed.b.chars.map(row=>row.uuid),['second'])
    assert.deepEqual(errors,[])
    assert.ok(!requests.slice(start).some(call=>!call.startsWith('GET ')))
  } finally { await peer.close() }
}

// Two independent clients share IndexedDB. Hold only the first *response* so
// the server processes 2024 before RED but the browser receives them in reverse.
async function editionRace(page,url,capture,requests,saved){
  const peer=await page.context().newPage()
  const endpoint=url+'api/account/game-context'
  const gate=Promise.withResolvers()
  const entered=Promise.withResolvers()
  const errors=[]
  peer.on('pageerror',err=>errors.push(err.message))
  const hold=async route=>{
    try{
      const response=await route.fetch()
      assert.equal(response.status(),200)
      entered.resolve((await response.json()).gameContext.sourceVersionId)
      await gate.promise
      await route.fulfill({response})
    }catch(error){entered.reject(error);await route.abort()}
  }
  try{
    await peer.setViewportSize({width:1280,height:940})
    const mounted=peer.waitForResponse(r=>r.url()===url+'api/chars' && r.ok())
    await peer.goto(url+'#/chars')
    await mounted
    await peer.waitForTimeout(1000)
    await peer.mouse.click(100,164)
    await peer.waitForTimeout(600)
    await page.route(endpoint,hold)
    await page.mouse.click(207,271)
    const timeout=page.waitForTimeout(12000).then(()=>{throw Error('Missing first edition request')})
    assert.equal(await Promise.race([entered.promise,timeout]),2)
    const [response]=await Promise.all([peer.waitForResponse(endpoint,{timeout:8500}),peer.mouse.click(135,446)])
    assert.equal(response.status(),200)
    assert.equal((await response.json()).gameContext.sourceVersionId,4)
    for(let i=0;i<80 && (await profileRecords(peer)).profile?.user.gameContext.sourceVersionId!==4;i++)
      await peer.waitForTimeout(100)
    const updated=await profileRecords(peer)
    assert.deepEqual(updated.profile,{...saved.profile,user:{...saved.profile.user,gameContext:(await response.json()).gameContext}})
    const first=page.waitForResponse(endpoint,{timeout:8500})
    gate.resolve()
    assert.equal((await (await first).json()).gameContext.sourceVersionId,2)
    await capture('edition-conflict',1200)
    const retained=await profileRecords(page)
    assert.deepEqual(retained.profile,updated.profile)
    assert.deepEqual(retained.a,saved.a)
    assert.equal(requests.filter(r=>r==='PUT /account/game-context').length,2)
    await page.unroute(endpoint,hold)
    const caption={x:51,y:132,width:156,height:29}
    const expected=await peer.screenshot({clip:caption})
    assert.ok((await page.screenshot({clip:caption})).equals(expected),'edition after delayed reply')
    const reload=page.waitForResponse(r=>r.url()===url+'api/chars' && r.ok())
    await page.reload()
    await reload
    await capture('edition-reloaded',1400)
    assert.ok((await page.screenshot({clip:caption})).equals(expected),'edition after reload')
    assert.deepEqual((await profileRecords(page)).profile,updated.profile)
    assert.deepEqual(errors,[])
    console.log('Verified 2024 then RED with reversed responses, owner profile and reload')
  }finally{
    gate.resolve()
    await page.unroute(endpoint,hold)
    await peer.close()
  }
}

export const profileRecords=async target=>target.evaluate(async()=>{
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

// Response headers can arrive before Compose has committed its acknowledgement.
// Observe the actual account and persisted draft before closing the current tab.
export async function waitForSavedSheet(page,owner,id,version,count,{includeRaw=false}={}){
  for(let i=0;i<80;i++){
    const state=await page.evaluate(async ({owner,id,includeRaw})=>{
      const db=await new Promise((ok,fail)=>{
        const req=indexedDB.open('dndshare-compose')
        req.onsuccess=()=>ok(req.result)
        req.onerror=()=>fail(req.error)
      })
      try{
        return await new Promise((ok,fail)=>{
          const tx=db.transaction('records')
          const store=tx.objectStore('records')
          const prefix='account:'+owner+':'
          const sheet=store.get(prefix+'sheet:'+id)
          const queue=store.get(prefix+'pending')
          const profile=store.get('profile')
          tx.onabort=()=>fail(tx.error)
          tx.oncomplete=()=>{
            const record=JSON.parse(sheet.result??'null')
            ok({...(includeRaw?{raw:sheet.result}:{}),version:record?.sheet?.version,draft:record?.draft,
              queue:JSON.parse(queue.result??'null'),profile:JSON.parse(profile.result??'null')?.user?.id})
          }
        })
      }finally{db.close()}
    },{owner,id,includeRaw})
    if(state.profile===owner && state.version===version && state.draft?.edits?.length===count &&
      (count || !state.draft.sending))return state
    await page.waitForTimeout(100)
  }
  throw Error('Expected sheet version '+version+' with '+count+' pending edits')
}
