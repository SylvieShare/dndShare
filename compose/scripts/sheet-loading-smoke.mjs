import assert from 'node:assert/strict'
import {waitForCanvasLabel} from './canvas-actions.mjs'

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
  await waitForCanvasLabel(page,{x:118,y:298,width:132,height:25})
  async function holdSheet(check,fromList=false) {
    let release
    const gate=new Promise(resolve=>release=resolve)
    let sending
    const delay=route=>sending=gate.then(()=>route.continue())
    await page.route(endpoint,delay)
    try {
      const request=page.waitForRequest(endpoint,{timeout:10_000})
      if(fromList)await page.mouse.click(152,315,{delay:50})
      else await page.goto(url+'#/char/hero')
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
  },true)
  await capture('sheet-loading-ready',1200)
  const ready=await strengthInk(page)
  assert.ok(ready.valuePixels>20)
  assert.ok(Math.abs(ready.accent-pending.accent)<=4,'Stats occupy the same vertical position')
  const list=page.waitForResponse(url+'api/chars',{timeout:10_000})
  await page.goto(url+'#/chars')
  assert.ok((await list).ok())
  await page.waitForTimeout(750)
  await holdSheet(async ()=>{
    await capture('sheet-loading-repeat',460)
    const warm=await strengthInk(page)
    assert.ok(warm.valuePixels>20,'The saved sheet remains readable while the server response is pending')
    assert.equal(warm.accent,ready.accent)
  })

  for(const [width,height,id,section] of [[390,915,'hero','spells'],[834,1100,'hero','spells'],
    [1440,980,'hero','spells'],[390,915,'runner','personality'],[390,915,'night','base']]) {
    const target=url+'api/char/'+id
    const route='#/char/'+id+'?tab='+section
    const cold=await page.context().browser().newPage({viewport:{width,height},locale:'ru-RU'})
    try {
      let release
      const gate=new Promise(resolve=>release=resolve)
      let sending
      await cold.route(target,route=>sending=gate.then(()=>route.continue()))
      try {
        const request=cold.waitForRequest(target,{timeout:10_000})
        await cold.goto(url+route)
        await request
        await verifyUnknownSheet(cold)
        const name=id==='hero'?'magic':id
        await cold.screenshot({path:'build/smoke/sheet-loading-'+name+'-'+width+'.png'})
        assert.equal(new URL(cold.url()).hash,route)
      } finally {release();await sending}
    } finally {await cold.close()}
  }
  console.log('Sheet loading geometry, warm reopening during a delayed refresh and a cold spell deep link passed')
}

export async function verifyUnknownSheet(page){
  const {width,height}=page.viewportSize()
  await waitForCanvasLabel(page,{x:width/2-85,y:Math.floor(height/2)-20,width:180,height:40},90)
  // Exclude the persistent desktop navigation rail from the sheet region.
  const left=width>=1280?80:12
  const strip=await page.screenshot({clip:{x:left,y:84,width:width-left-12,height:112}})
  const bright=await page.evaluate(async data=>{
    const image=new Image()
    image.src='data:image/png;base64,'+data
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const ctx=canvas.getContext('2d')
    ctx.drawImage(image,0,0)
    const pixels=ctx.getImageData(0,0,image.width,image.height).data
    return pixels.some((channel,i)=>i%4!==3 && channel>100)
  },strip.toString('base64'))
  assert.equal(bright,false,'game controls rendered before the template was known')
}
