import assert from 'node:assert/strict'

// Playback uses a temporary test-pattern stream. No remote asset or production account is contacted.
export async function testPattern(page) {
  const values=await page.evaluate(async()=>{
    const canvas=document.createElement('canvas')
    canvas.width=320
    canvas.height=180
    const ctx=canvas.getContext('2d')
    const stream=canvas.captureStream(12)
    const recorder=new MediaRecorder(stream,{mimeType:'video/webm;codecs=vp8'})
    const chunks=[]
    const stopped=new Promise((resolve,reject)=>{
      recorder.ondataavailable=event=>chunks.push(event.data)
      recorder.onerror=reject
      recorder.onstop=resolve
    })
    recorder.start()
    for(let i=0;i<10;i++){
      ctx.fillStyle='#322e68'
      ctx.fillRect(0,0,320,180)
      ctx.fillStyle='#58b598'
      ctx.fillRect(0,66,32*(i+1),48)
      await new Promise(resolve=>setTimeout(resolve,110))
    }
    recorder.stop()
    await stopped
    for(const track of stream.getTracks())track.stop()
    return Array.from(new Uint8Array(await new Blob(chunks).arrayBuffer()))
  })
  return Buffer.from(values)
}

export async function checkVideo(page) {
  await page.waitForFunction(()=>document.querySelector('video')?.readyState>=2,null,{timeout:8500})
  const meta=await page.locator('video').evaluate(async el=>{
    el.muted=true
    await el.play()
    return [el.videoWidth,el.videoHeight,el.controls,el.playsInline]
  })
  assert.deepEqual(meta,[320,180,true,true])
}

export async function displaySmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const first=requests.length
  await page.goto(url+'#/screen/SHOW')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('display-turn',1800)
  assert.ok(requests.slice(first).includes('GET /public/sessions/SHOW/encounter'))
  assert.ok(requests.slice(first).includes('GET /public/sessions/SHOW/presentation/events'))
  assert.ok(!requests.slice(first).some(r=>r.includes('/sessions/table')||r.includes('error-report-review')))
  await page.setViewportSize({width:1440,height:980})
  await capture('display-turn-wide')
  const original=await page.evaluate(async()=>await (await fetch('/api/sessions/table/presentation')).json())
  const buffer=await testPattern(page)
  const clip='https://storage.yandexcloud.net/dndshare/fixtures/clip.webm'
  let videoRequests=0
  const serve=async route=>{
    videoRequests++
    await route.fulfill({status:200,contentType:'video/webm',body:buffer,headers:{'cache-control':'no-store'}})
  }
  await page.route(clip,serve)
  async function update(changes) {
    await page.evaluate(async state=>{
      const response=await fetch('/api/sessions/table/presentation',{method:'PUT',body:JSON.stringify(state)})
      if(!response.ok)throw Error('Display fixture did not accept state')
    },{...original,...changes})
  }
  try {
    await update({mode:'material',materialId:22,effect:'snow',transition:'fade',visible:true})
    await page.goto(url+'#/screen/DEMO')
    await capture('display-weather',1500)
    await update({mode:'material',materialId:44,visible:true})
    await checkVideo(page)
    await page.waitForFunction(()=>document.querySelector('video')?.currentTime>.08,null,{timeout:5000})
    await capture('display-video',150)
    await page.setViewportSize({width:390,height:915})
    await page.waitForTimeout(700)
    const box=await page.locator('video').boundingBox()
    assert.ok(box.width<=390&&box.height<=915&&box.width>310&&box.y>=40)
    await page.waitForTimeout(2600)
    await checkVideoBack(page)
    assert.equal(videoRequests,1,'A refresh restarted the same video')
    await update({mode:'material',materialId:44,visible:false})
    await page.waitForFunction(()=>!document.querySelector('video'),null,{timeout:2750})
    const hidden=await (await page.request.get(url+'api/public/sessions/DEMO/presentation')).json()
    assert.equal(hidden.visible,false)
    assert.ok(!('material' in hidden)&&!('materialId' in hidden))
    await capture('display-blackout')
  } finally {
    await update({})
    await page.unroute(clip,serve)
  }
}

// The rectangle alone cannot catch a compositor that obscures the canvas
// above the video. The back arrow must remain visible and operable.
export async function checkVideoBack(page) {
  const edge=page.viewportSize().width
  const shot=await page.screenshot({clip:{x:edge-50,y:0,width:50,height:48}})
  const white=await page.evaluate(async encoded=>{
    const image=new Image()
    image.src='data:image/png;base64,'+encoded
    await image.decode()
    const ctx=document.createElement('canvas').getContext('2d')
    ctx.drawImage(image,0,0)
    const rgba=ctx.getImageData(0,0,image.width,image.height).data
    let bright=0
    for(let i=0;i<rgba.length;i+=4) if(Math.min(rgba[i],rgba[i+1],rgba[i+2])>200) bright++
    return bright
  },shot.toString('base64'))
  assert.ok(white>=12,'Video layer covered the back arrow: '+white+' light pixels')
}
