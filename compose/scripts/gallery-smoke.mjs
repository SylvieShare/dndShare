import assert from 'node:assert/strict'

// Fresh profile. Two different aspect ratios, one thumb/full pair and one small photo.
export async function gallerySmoke(page,url,capture,requests,output) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const actor=url+'api/char/portrait'
  const read=async()=> (await (await page.request.get(actor)).json()).data.values
  const pause=ms=>page.waitForTimeout(ms)
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:65});await pause(480)}
  async function bottom(target) {
    await target.mouse.move(222,683)
    // The final text layout can grow while the portrait and rules finish loading.
    for(let i=0;i<2;i++){
      await target.mouse.wheel(0,3200)
      await target.waitForTimeout(650)
    }
  }
  async function open(){
    await page.goto(url+'#/char/portrait?tab=personality')
    const ready=page.waitForResponse(r=>r.request().method()==='GET' && r.url()===actor && r.ok())
    await page.reload()
    await ready
    await page.waitForSelector('canvas')
    await pause(1400)
    await bottom(page)
  }
  function mutation(){
    return page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:10000})
  }
  await open()
  const original=await read()
  const input=await page.evaluate(()=>[[640,320],[80,130]].map(([w,h])=>{
    const canvas=document.createElement('canvas')
    canvas.width=w;canvas.height=h
    const ctx=canvas.getContext('2d')
    const gradient=ctx.createLinearGradient(0,0,w,h)
    gradient.addColorStop(0,w>h?'#664984':'#654331')
    gradient.addColorStop(1,w>h?'#153d62':'#432445')
    ctx.fillStyle=gradient;ctx.fillRect(0,0,w,h)
    ctx.fillStyle='#ffcb99';ctx.beginPath()
    ctx.arc(.62*w,.32*h,.15*Math.min(w,h),0,Math.PI*2);ctx.fill()
    return canvas.toDataURL('image/png').split(',')[1]
  }))
  const uploads=requests.filter(r=>r==='POST /storage/images').length
  await capture('gallery-before-upload')
  const picker=page.waitForEvent('filechooser',{timeout:5500})
  await tap(87,800)
  const files=await picker
  assert.ok(files.isMultiple())
  const uploaded=mutation()
  await files.setFiles(input.map((img,i)=>({name:i?'Башня.png':'Вечер.png',mimeType:'image/png',buffer:Buffer.from(img,'base64')})))
  const response=await uploaded
  assert.ok(response.ok())
  const patches=response.request().postDataJSON().patches
  assert.equal(requests.filter(r=>r==='POST /storage/images').length,uploads+3)
  assert.equal(patches.length,2)
  const actual=await read()
  const [a,b]=actual.person_photos
  assert.equal(actual.ava,original.ava)
  assert.deepEqual(actual.person_photos.map(r=>r.name),['Вечер.png','Башня.png'])
  assert.notEqual(a.uid,b.uid)
  assert.notEqual(a.thumbnailId,a.imageId)
  assert.equal(b.thumbnailId,b.imageId)
  assert.deepEqual(patches.map(p=>[p.op,p.path[2].id]),[['insert',a.uid],['insert',b.uid]])
  await pause(910)
  await open()
  await capture('gallery-restored')
  await tap(166,676)
  await capture('gallery-menu')
  await tap(93,774)
  await capture('gallery-full')
  await page.keyboard.press('Escape')
  await pause(500)
  await tap(166,676)
  const getting=page.waitForEvent('download',{timeout:6500})
  await tap(96,816)
  const file=await getting
  assert.equal(file.suggestedFilename(),'Вечер.png')
  const {readFileSync}=await import('node:fs')
  const bytes=readFileSync(await file.path())
  assert.deepEqual([bytes.readUInt32BE(16),bytes.readUInt32BE(20)],[640,320])
  await tap(166,676)
  await tap(72,863)
  await capture('gallery-confirm')
  assert.deepEqual((await read()).person_photos,[a,b])
  const removing=mutation()
  await tap(276,517)
  const removed=await removing
  assert.ok(removed.ok())
  const [cut]=removed.request().postDataJSON().patches
  assert.equal(cut.op,'remove')
  assert.equal(cut.path.at(-1).id,a.uid)
  assert.deepEqual((await read()).person_photos,[b])
  await pause(800)
  await tap(355,42)
  await tap(182,326)
  await capture('gallery-undo')
  const restored=mutation()
  await tap(155,420)
  assert.ok((await restored).ok())
  await pause(950)
  assert.deepEqual((await read()).person_photos,[a,b])
  const blocked=[]
  const intercept=r=>{blocked.push(r.request().url());return r.abort()}
  const pattern=url+'api/storage/images/**'
  await page.route(pattern,intercept)
  try {
    await open()
    await tap(166,676)
    await tap(93,774)
    await capture('gallery-cached')
    assert.deepEqual(blocked,[])
    await page.keyboard.press('Escape')
  } finally {await page.unroute(pattern,intercept)}
  const viewer=await page.context().newPage()
  const changed=[]
  try {
    await viewer.setViewportSize({width:390,height:915})
    await viewer.route('**/*',async r=>{
      const req=r.request()
      if(!req.url().startsWith(url))return r.abort()
      if(req.method()!=='GET')changed.push(req.url())
      if(req.url()===url+'api/char/visitor'){
        const source=await (await page.request.get(actor)).json()
        return r.fulfill({json:{...source,uuid:'visitor',userId:27,publicVisible:true}})
      }
      return r.continue()
    })
    await viewer.goto(url+'#/char/visitor?tab=personality')
    await viewer.waitForSelector('canvas')
    await viewer.waitForTimeout(1830)
    await bottom(viewer)
    await viewer.mouse.click(181,686)
    await viewer.waitForTimeout(620)
    const {writeFileSync}=await import('node:fs')
    const {join}=await import('node:path')
    if(output)writeFileSync(join(output,'gallery-visitor.png'),await viewer.screenshot())
    assert.deepEqual(changed,[])
  } finally {await viewer.close()}
  assert.ok(!requests.some(r=>r.startsWith('DELETE /storage/images/')))
}
