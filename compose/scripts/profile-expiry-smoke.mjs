import assert from 'node:assert/strict'
import {profileRecords} from './profile-boundary-smoke.mjs'

const read=async(page,key)=>page.evaluate(async key=>{
  const db=await new Promise((resolve,reject)=>{
    const req=indexedDB.open('dndshare-compose')
    req.onsuccess=()=>resolve(req.result)
    req.onerror=()=>reject(req.error)
  })
  try{
    return await new Promise((resolve,reject)=>{
      const req=db.transaction('records').objectStore('records').get(key)
      req.onsuccess=()=>resolve(req.result??null)
      req.onerror=()=>reject(req.error)
    })
  }finally{db.close()}
},key)

export async function profileExpirySmoke(page,url,capture){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/',endpoint=root+'char/hero'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:40});await page.waitForTimeout(600)}
  const wait=async check=>{
    const limit=Date.now()+14000
    do{
      if(await check())return
      await page.waitForTimeout(200)
    }while(Date.now()<limit)
    assert.fail('Unexpected profile state: '+JSON.stringify((await profileRecords(page)).keys))
  }
  const user=(await (await page.request.get(root+'user/checkAuth')).json()).user
  const original=await (await page.request.get(endpoint)).json()
  const other={...user,id:9,login:'other',roles:[]}
  const writes=[]
  let identity=user
  const commit=process.argv.includes('--receipt-lost')
  const renew=process.argv.includes('--renew-session')
  const label=renew?'expiry-renew':commit?'expiry-receipt':'expiry'
  await page.route(root+'user/checkAuth',route=>route.fulfill({json:{auth:!!identity,user:identity}}))
  await page.route(root+'chars',route=>identity===user?route.continue():route.fulfill({json:{chars:[],sessionsByChar:{}}}))
  await page.route(endpoint+'/data',async route=>{
    assert.equal(identity,user)
    writes.push(route.request().postData())
    if(writes.length!==1){
      // A slow receipt must survive navigation from the guest page back to the editor.
      if(renew)await new Promise(resolve=>setTimeout(resolve,1100))
      return route.continue()
    }
    if(commit)assert.ok((await route.fetch()).ok())
    identity=null
    await route.fulfill({status:401,json:{}})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/hero?tab=journal')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture(label+'-initial',2400)
  await tap(135,267)
  await tap(120,385)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('Moonstone Archive',{delay:30})
  await capture(label+'-edit',600)
  await tap(317,490)
  await wait(async()=>!!await read(page,'sealed-work:v1:7') && !(await profileRecords(page)).keys.some(k=>k.startsWith('account:7:')))
  const sealed=await read(page,'sealed-work:v1:7')
  assert.ok(sealed.length>100 && !sealed.includes('Moonstone') && !sealed.includes(original.data.values.name))
  assert.equal((await profileRecords(page)).profile,null)
  assert.ok(await page.evaluate(async()=>{
    const db=await new Promise((resolve,reject)=>{
      const req=indexedDB.open('dndshare-compose-draft-keys')
      req.onsuccess=()=>resolve(req.result)
      req.onerror=()=>reject(req.error)
    })
    try{
      const key=await new Promise((resolve,reject)=>{
        const req=db.transaction('keys').objectStore('keys').get('v1')
        req.onsuccess=()=>resolve(req.result)
        req.onerror=()=>reject(req.error)
      })
      return key instanceof CryptoKey && !key.extractable && key.algorithm.name==='AES-GCM'
    }finally{db.close()}
  }))
  await capture(label+'-guest')
  const restart=async()=>{
    await page.goto('about:blank')
    await page.goto(url+'#/chars')
    await page.waitForSelector('canvas')
  }
  if(renew){
    await tap(72,677)
    await page.keyboard.type('demo',{delay:85})
    await tap(78,747)
    await page.keyboard.type('demo',{delay:85})
    const login=page.waitForResponse(r=>r.url()===root+'user/auth',{timeout:9000})
    identity=user
    await tap(333,884)
    assert.equal((await (await login).json()).auth,true)
    await wait(async()=>page.url().includes('/char/hero?tab=journal'))
  }else{
    identity=other
    await restart()
    await wait(async()=>(await profileRecords(page)).profile?.user.id===9)
    await capture(label+'-other',1400)
    assert.equal(writes.length,1)
    assert.equal(await read(page,'sealed-work:v1:7'),sealed)
    assert.equal(await read(page,'account:9:sheet:hero'),null)
    assert.equal(await read(page,'account:7:sheet:hero'),null)
    identity=user
    await restart()
  }
  await wait(async()=>writes.length>=2 && !(await read(page,'account:7:pending')))
  assert.deepEqual(writes,[writes[0],writes[0]])
  assert.equal(await read(page,'sealed-work:v1:7'),null)
  const updated=await (await page.request.get(endpoint)).json()
  assert.equal(updated.version,original.version+1)
  assert.ok(updated.data.values.notes.includes('Moonstone Archive'))
  assert.deepEqual(JSON.parse(await read(page,'account:7:sheet:hero')).sheet.data,updated.data)
  await page.goto(url+'#/char/hero?tab=journal')
  await capture(label+'-restored',1800)
  assert.equal(writes.length,2)
  console.log(label,'owner-only recovery and exactly one server edit')
}
