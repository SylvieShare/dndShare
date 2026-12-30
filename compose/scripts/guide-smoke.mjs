import assert from 'node:assert/strict'
import {waitForPrimaryAction,waitForCanvasLabel} from './canvas-actions.mjs'

// The Compose popup is a separate canvas. Locate its rendered primary button,
// including the top-aligned layout when a target is below the screen midpoint.
export async function primary(page,clip) {
  const shot=await page.screenshot({clip})
  return page.evaluate(async data=>{
    const img=new Image()
    img.src='data:image/png;base64,'+data
    await img.decode()
    const canvas=document.createElement('canvas')
    canvas.width=img.width
    canvas.height=img.height
    const ctx=canvas.getContext('2d')
    ctx.drawImage(img,0,0)
    const {width:w,height:h}=canvas
    const pixels=ctx.getImageData(0,0,w,h).data
    let best=null,band=null
    for(let y=0;y<h;y++){
      let left=w,right=-1,count=0
      for(let x=0;x<w;x++){
        const i=(y*w+x)*4
        if(pixels[i]>95&&pixels[i]<156&&pixels[i+1]<130&&pixels[i+2]>188){
          left=Math.min(left,x);right=Math.max(right,x);count++
        }
      }
      if(count<52 || right-left>225){band=null;continue}
      band??={top:y,left,right}
      if(!best || y-band.top>best.height)
        best={x:(left+right)/2,y:(y+band.top)/2,height:y-band.top}
    }
    return best?.height>=17?best:null
  },shot.toString('base64'))
}

export async function guideSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const width=Number(process.argv.find(arg=>arg.startsWith('--guide-width='))?.split('=')[1]||390)
  const phone=width<=600, small=width<=760
  await page.setViewportSize({width,height:width>=1200?1000:915})
  const base=url+'api/account/tutorials'
  const sheet={flowId:'character',sourceKey:'edition:1',device:phone?'mobile':'desktop'}
  const table={flowId:'session-dm',sourceKey:'source:1',device:small?'mobile':'desktop'}
  const player={...table,flowId:'session-player'}
  const reset=async key=>{
    const result=await page.request.post(base+'/reset',{data:key})
    assert.ok(result.ok())
  }
  const load=async path=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===base&&r.ok(),{timeout:15000})
    await page.goto(url+'#/'+path)
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1400)
  }
  const shot=async label=>capture('guide-'+width+'-'+label,170)
  async function next(name){
    const button=await primary(page)
    assert.ok(button,'No guide button: '+name)
    await page.mouse.click(button.x,button.y,{delay:30})
    await page.waitForTimeout(520)
  }
  async function finish(key,status,click){
    const saved=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url()===base,{timeout:8500})
    await click()
    const result=await saved
    assert.ok(result.ok())
    assert.deepEqual(result.request().postDataJSON(),{...key,status,revision:59})
    await page.waitForTimeout(650)
  }
  if(process.argv.includes('--guide-editor')){
    assert.equal(width,390)
    await reset(sheet)
    await page.goto('about:blank')
    const gate=Promise.withResolvers()
    const received=page.waitForRequest(r=>r.url()===base && r.method()==='GET',{timeout:15000})
    await page.route(base,async route=>{
      const response=await route.fetch()
      await gate.promise
      await route.fulfill({response})
    },{times:1})
    await page.goto(url+'#/char/hero')
    const marker=requests.length
    try {
      await received
      await waitForCanvasLabel(page,{x:168,y:36,width:63,height:25},40)
      await page.mouse.click(356,38,{delay:50})
      await waitForCanvasLabel(page,{x:121,y:309,width:116,height:16})
      await page.mouse.click(173,184,{delay:50})
      await waitForPrimaryAction(page,310,881)
    } finally { gate.resolve() }
    await page.waitForTimeout(1000)
    await shot('delayed-editor')
    await waitForPrimaryAction(page,310,881)
    await page.mouse.click(180,881,{delay:50})
    await page.waitForTimeout(750)
    assert.equal(await primary(page),null)
    assert.ok(!requests.slice(marker).some(r=>r.startsWith('PATCH ')||r.startsWith('PUT /account/tutorials')))
    await load('char/hero')
    await shot('next-visit')
    assert.ok(await primary(page),'the pending guide must return on a new visit')
    return
  }
  if(process.argv.includes('--guide-controls')){
    assert.equal(width,390)
    const tap=async(x,y)=>{
      await page.mouse.click(x,y,{delay:30})
      await page.waitForTimeout(500)
    }
    const profiles=async()=> (await (await page.request.get(base)).json()).tutorials
    const before=await profiles()
    const first=requests.length
    await page.goto(url+'#/account')
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1700)
    await tap(65,190)
    await shot('reset')
    const resetResponse=page.waitForResponse(r=>r.url()===base+'/reset',{timeout:5000})
    await tap(305,798)
    const response=await resetResponse
    assert.deepEqual(response.request().postDataJSON(),sheet)
    assert.deepEqual(await profiles(),before.filter(row=>!Object.entries(sheet).every(([k,v])=>row[k]===v)))
    await load('char/hero?tab=weapons')
    await next('first')
    await tap(243,862)
    await shot('back')
    await page.route(base,route=>route.fulfill({status:503,json:{error:'Unavailable'}}),{times:1})
    await tap(310,710)
    await shot('retry')
    await finish(sheet,'dismissed',()=>next('retry skip'))
    await load('char/hero?tab=weapons')
    assert.equal(await primary(page),null)
    assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),['POST /account/tutorials/reset','PUT /account/tutorials'])
    await page.request.put(base,{data:{...table,revision:58,status:'completed'}})
    const completed=await profiles()
    await load('sessions/table?view=combat')
    await tap(356,32)
    assert.ok(await primary(page))
    await tap(310,710)
    assert.equal(await primary(page),null)
    assert.deepEqual(await profiles(),completed)
    console.log('Profile reset, back, skip retry and completed replay verified')
    return
  }
  for(const key of [sheet,table,player])await reset(key)
  const first=requests.length
  const original=await (await page.request.get(url+'api/char/hero')).json()
  async function walk(name,count,key,basePath){
    await load(basePath)
    const address=page.url()
    for(let i=1;i<=count;i++){
      await shot(name+'-'+i)
      assert.equal(page.url(),address,'Temporary guide view changed the route')
      if(i<count)await next(name+' '+i)
      else await finish(key,'completed',()=>next(name+' finish'))
    }
    assert.equal(page.url(),address)
    await shot(name+'-return')
  }
  await walk('sheet',width>=1280?11:12,sheet,'char/hero?tab=weapons')
  assert.ok(requests.slice(first).includes('GET /char/hero/journal'),'Journal preview did not open')
  assert.deepEqual(await (await page.request.get(url+'api/char/hero')).json(),original)
  await walk('master',16,table,'sessions/table?view=combat')
  const room=url+'api/sessions/table'
  await page.route(room,async route=>{
    const source=await route.fetch()
    const view=await source.json()
    await route.fulfill({json:{...view,myRole:'player',myCharUuid:'hero'}})
  })
  await walk('player',10,player,'sessions/table')
  const profiles=(await (await page.request.get(base)).json()).tutorials
  for(const key of [sheet,table,player])assert.ok(profiles.some(row=>row.flowId===key.flowId&&row.sourceKey===key.sourceKey&&row.device===key.device&&row.status==='completed'))
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),Array(3).fill('PUT /account/tutorials'))
  await load('sessions/table')
  await shot('seen')
  assert.equal(await primary(page),null)
  console.log('Sheet, GM and player completed without game writes or navigation changes',width)
}
