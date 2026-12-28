import assert from 'node:assert/strict'

// Standalone fixture. Intercept both routes on loopback and verify the actual uploaded image.
export async function previewSmoke(page,url,capture){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const sig='f'.repeat(64)
  const map=await (await page.request.get(url+'api/maps/library')).json()
  const models=await (await page.request.get(url+'api/maps/models')).json()
  await page.route(url+'api/maps/library/preview-context',r=>r.fulfill({json:{signature:sig,models,document:map.document}}))
  const uploads=[]
  await page.route(url+'api/maps/library/preview?signature='+sig,r=>{
    const req=r.request()
    uploads.push([req.method(),req.headers()['content-type'],req.postDataBuffer()])
    return r.fulfill({json:{previewUrl:'/api/maps/library/preview?signature='+sig}})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/maps')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2400)
  await page.mouse.click(191,445)
  await capture('new-map-preview',3000)
  assert.equal(uploads.length,0)
  const sent=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===url+'api/maps/library/preview?signature='+sig)
  await page.mouse.click(281,610)
  assert.equal((await sent).status(),200)
  assert.equal(uploads.length,1)
  const [method,type,image]=uploads[0]
  assert.equal(method,'POST')
  assert.equal(type,'image/webp')
  assert.equal(image.subarray(0,4).toString(),'RIFF')
  assert.equal(image.subarray(8,12).toString(),'WEBP')
  assert.ok(image.length<=1048576)
  const size=await page.evaluate(async data=>{
    const bitmap=await createImageBitmap(new Blob([Uint8Array.from(atob(data),c=>c.charCodeAt(0))],{type:'image/webp'}))
    try{return [bitmap.width,bitmap.height]}finally{bitmap.close()}
  },image.toString('base64'))
  assert.deepEqual(size,[800,500])
  console.log('Map preview WebP',size,image.length)
}

// Real WebP encoding and HTTP cancellation, with synthetic cards on loopback.
export async function autoPreviewSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/maps'
  const original=await (await page.request.get(root+'/library')).json()
  const models=await (await page.request.get(root+'/models')).json()
  const shape=original.document.objects.find(row=>row.modelId)
  const document={...original.document,tiles:[],objects:[{...shape,x:7,y:5,scale:3,placement:null}]}
  const cards=Array.from({length:15},(_,i)=>({...original,id:'card-'+i,name:'Берег '+i,
    tileCount:0,objectCount:1,previewSignature:(i+1).toString(16).repeat(64),owned:i!==2}))
  const editor={...cards[0],id:'editor',document}
  const byId=new Map([...cards,editor].map(m=>[m.id,m]))
  const contexts=[],uploads=[],images=new Map()
  let running=0,maxRunning=0
  await page.route(root+'?scope=own',route=>route.fulfill({json:cards}))
  await page.route(root+'/editor',route=>route.fulfill({json:editor}))
  const contextPath=root+'/*/preview-context'
  await page.route(contextPath,async route=>{
    const id=new URL(route.request().url()).pathname.split('/').at(-2)
    const map=byId.get(id)
    assert.ok(map?.owned,id)
    contexts.push(id)
    running++
    maxRunning=Math.max(maxRunning,running)
    try{
      await new Promise(resolve=>setTimeout(resolve,220))
      await route.fulfill({json:{signature:map.previewSignature,models,
        document:id==='card-1'?original.document:document}})
    } finally { running-- }
  })
  await page.route(root+'/*/preview?signature=*',async route=>{
    const req=route.request()
    const address=new URL(req.url())
    const id=address.pathname.split('/').at(-2)
    assert.equal(address.searchParams.get('signature'),byId.get(id).previewSignature)
    if(req.method()==='POST'){
      const bytes=req.postDataBuffer()
      assert.equal(req.headers()['content-type'],'image/webp')
      assert.equal(bytes.subarray(8,12).toString(),'WEBP')
      uploads.push(id)
      images.set(id,bytes)
      await route.fulfill({json:{previewUrl:address.pathname+address.search}})
    } else await route.fulfill({body:images.get(id),contentType:'image/webp'})
  })
  await page.setViewportSize({width:1100,height:840})
  await page.goto(url+'#/maps')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('preview-auto-library',4800)
  assert.ok(uploads.includes('card-0'),JSON.stringify({contexts,uploads}))
  assert.equal(maxRunning,1)
  assert.equal(uploads.length,new Set(uploads).size)
  assert.ok(contexts.includes('card-1')&&!uploads.includes('card-1'),'An incomplete scene was uploaded')
  assert.ok(!contexts.includes('card-2')&&!contexts.includes('card-14'))
  const start=contexts.length
  await page.goto(url+'#/sessions/table?view=maps')
  await page.setViewportSize({width:390,height:915})
  await page.waitForTimeout(1700)
  await page.mouse.click(51,205)
  await page.waitForTimeout(550)
  await page.mouse.click(91,250)
  await capture('preview-auto-session',1700)
  assert.equal(contexts.length,start,'The session picker started rendering')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(550)
  await page.goto(url+'#/maps/editor/editor')
  await page.waitForTimeout(3000)
  await page.mouse.move(160,450)
  await page.mouse.down()
  await page.waitForTimeout(6500)
  assert.ok(!contexts.includes('editor'),'A gesture did not pause the editor timer')
  await page.mouse.up()
  const posted=page.waitForResponse(r=>r.request().method()==='POST'&&r.url().startsWith(root+'/editor/preview?'),{timeout:14000})
  const released=Date.now()
  await posted
  assert.ok(Date.now()-released>=7800)
  assert.equal(uploads.filter(id=>id==='editor').length,1)
  // Hold a context in flight and leave the library without unloading the Wasm app.
  const path=root+'/card-0/preview-context'
  const before=uploads.length
  await page.evaluate(path=>{
    const fetch=window.fetch
    window.contextAborted=false
    window.fetch=(address,options)=>{
      if(new URL(address,window.location.href).href===path)
        options.signal.addEventListener('abort',()=>{window.contextAborted=true},{once:true})
      return fetch(address,options)
    }
  },path)
  let release
  const wait=new Promise(resolve=>{release=resolve})
  await page.route(path,async route=>{
    await wait
    await route.fulfill({json:{signature:cards[0].previewSignature,document,models}}).catch(()=>{})
  })
  const waiting=page.waitForRequest(r=>r.url()===path,{timeout:8000})
  await page.goto(url+'#/maps')
  await waiting
  try {
    await page.goto(url+'#/handbook')
    await page.waitForFunction(()=>window.contextAborted,null,{timeout:4000})
  } finally {release()}
  await page.waitForTimeout(600)
  assert.equal(uploads.length,before,'A discarded context generated an upload')
  assert.ok(!requests.some(r=>r.startsWith('PATCH /maps/')))
}
