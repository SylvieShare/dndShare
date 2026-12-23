import assert from 'node:assert/strict'

// Sample the actual drawing because the Compose sheet is painted into a canvas.
async function strengthInk(page) {
  const shot=await page.screenshot()
  return page.evaluate(async data => {
    const source=new Image()
    source.src='data:image/png;base64,'+data
    await source.decode()
    const canvas=document.createElement('canvas')
    canvas.width=source.naturalWidth
    canvas.height=source.naturalHeight
    const context=canvas.getContext('2d')
    context.drawImage(source,0,0)
    const stride=canvas.width*4
    const image=context.getImageData(0,0,canvas.width,canvas.height).data
    const matching=(x,y)=>{
      const offset=y*stride+x*4
      return Math.abs(image[offset]-237)<=2 && Math.abs(image[offset+1]-145)<=2 &&
        Math.abs(image[offset+2]-134)<=2
    }
    let accent=null
    let valuePixels=0
    for(let y=205;y<310;y++) {
      if(accent===null && matching(21,y))accent=y
      for(let x=28;x<184;x++) if(matching(x,y))valuePixels++
    }
    return {accent,valuePixels}
  },shot.toString('base64'))
}

export async function sheetLoadingSmoke(page,url,capture) {
  await page.setViewportSize({width:390,height:915})
  await page.waitForURL(url+'#/chars')
  const endpoint=url+'api/char/hero'
  async function holdSheet(check) {
    let release
    const gate=new Promise(resolve=>release=resolve)
    let sending
    const delay=route=>sending=gate.then(()=>route.continue())
    await page.route(endpoint,delay)
    try {
      const request=page.waitForRequest(endpoint,{timeout:10_000})
      await page.goto(url+'#/char/hero')
      await request
      await check()
    } finally {
      release()
      await sending
      await page.unroute(endpoint,delay)
    }
  }

  let pending
  await holdSheet(async ()=>{
    await capture('sheet-loading-stats',650)
    pending=await strengthInk(page)
    assert.notEqual(pending.accent,null)
    assert.equal(pending.valuePixels,0)
  })
  await capture('sheet-loading-ready',1200)
  const ready=await strengthInk(page)
  assert.ok(ready.valuePixels>20)
  assert.ok(Math.abs(ready.accent-pending.accent)<=4,'Stats occupy the same vertical position')
  const list=page.waitForResponse(url+'api/chars',{timeout:10_000})
  await page.goto(url+'#/chars')
  assert.ok((await list).ok())
  await holdSheet(async ()=>{
    await capture('sheet-loading-repeat',460)
    const warm=await strengthInk(page)
    assert.ok(warm.valuePixels>20,'The saved sheet remains readable while the server response is pending')
    assert.equal(warm.accent,ready.accent)
  })

  for(const [width,height] of [[390,915],[834,1100],[1440,980]]) {
    const cold=await page.context().browser().newPage({viewport:{width,height},locale:'ru-RU'})
    try {
      let release
      const gate=new Promise(resolve=>release=resolve)
      let sending
      await cold.route(endpoint,route=>sending=gate.then(()=>route.continue()))
      try {
        const request=cold.waitForRequest(endpoint,{timeout:10_000})
        await cold.goto(url+'#/char/hero?tab=spells')
        await request
        await cold.waitForTimeout(500)
        await cold.screenshot({path:'build/smoke/sheet-loading-magic-'+width+'.png'})
        assert.equal(new URL(cold.url()).hash,'#/char/hero?tab=spells')
      } finally {release();await sending}
    } finally {await cold.close()}
  }
  console.log('Sheet loading geometry, warm reopening during a delayed refresh and a cold spell deep link passed')
}
