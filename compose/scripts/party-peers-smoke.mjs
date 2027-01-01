import assert from 'node:assert/strict'
import path from 'node:path'

export async function partyPeers(page,url,capture,output){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table'
  const memberContext=await page.context().browser().newContext({locale:'ru-RU',viewport:{width:390,height:915},
    extraHTTPHeaders:{'x-test-role':'player'}})
  const player=await memberContext.newPage()
  const errors=[]
  player.on('pageerror',error=>errors.push(error.message))
  player.on('response',r=>{if(r.status()>=400&&!(r.status()===403&&r.url()===root))errors.push(r.status()+' '+r.url())})
  const shot=async label=>player.screenshot({path:path.join(output,'peers-'+label+'.png')})
  const tap=async(target,x,y)=>{await target.mouse.click(x,y,{delay:70});await target.waitForTimeout(570)}
  const live=target=>target.waitForResponse(r=>r.url().startsWith(root+'/live')&&r.ok(),{timeout:10000})
  try{
    await page.setViewportSize({width:390,height:1180})
    const connected=Promise.all([live(page),live(player)])
    await Promise.all([page.goto(url+'#/sessions/table'),player.goto(url+'#/sessions/table')])
    await connected
    await capture('peers-master',1650)
    await tap(player,308,694)
    await shot('player')
    const privateReads=[]
    const trace=request=>{ if(request.url().includes('/api/char/mira'))privateReads.push(request.url()) }
    player.on('request',trace)
    await tap(player,140,788)
    assert.equal(player.url(),url+'#/sessions/table')
    assert.deepEqual(privateReads,[])
    player.off('request',trace)
    await tap(page,114,31)
    await capture('peers-members')
    const reorder=page.waitForResponse(r=>r.url()===root+'/participants-order',{timeout:5000})
    await page.mouse.move(132,695)
    await page.mouse.down()
    await page.waitForTimeout(730)
    await page.mouse.move(139,849,{steps:10})
    await page.mouse.up()
    assert.deepEqual((await reorder).request().postDataJSON().ids,[42,27])
    await capture('peers-reordered')
    await shot('changed')
    await tap(page,137,827)
    await capture('peers-actions')
    await tap(page,126,1010)
    await capture('peers-palette')
    const color=page.waitForResponse(r=>r.url()===root+'/participants/27/color',{timeout:5000})
    await tap(page,202,826)
    assert.equal((await color).request().postDataJSON().color,'#3b82f6')
    await shot('color')
    const calculator=live(page)
    await tap(page,137,827)
    await tap(page,125,966)
    await page.waitForURL(url+'#/char/hero?tab=health&session=table')
    await calculator
    await capture('peers-health',850)
    const sheet=await page.context().newPage()
    await sheet.setViewportSize({width:390,height:915})
    const link=live(sheet)
    await sheet.goto(url+'#/char/hero?session=table')
    await link
    await sheet.waitForTimeout(1400)
    await sheet.screenshot({path:path.join(output,'peers-sheet.png')})
    const updated=sheet.waitForResponse(r=>r.url()===url+'api/char/hero'&&r.ok(),{timeout:8000})
    const change=await page.request.post(url+'api/fixture/hero-version')
    assert.equal((await (await updated).json()).version,(await change.json()).version)
    await sheet.waitForTimeout(900)
    await sheet.screenshot({path:path.join(output,'peers-updated.png')})
    const returned=live(page)
    await page.goBack()
    await returned
    await tap(page,114,31)
    await tap(page,127,830)
    await tap(page,82,1110)
    await capture('peers-confirm')
    const own=await player.context().newPage()
    // Simulate a stale membership result after the server has already stopped its stream.
    await own.route(url+'api/char/hero/sessions',route=>route.fulfill({json:{sessions:[{uuid:'table',name:'Маяк на скалах'}]}}))
    const ownerLive=live(own)
    await own.goto(url+'#/char/hero')
    await ownerLive
    await own.waitForTimeout(1200)
    await own.screenshot({path:path.join(output,'peers-own.png')})
    const ownerDenied=own.waitForResponse(r=>r.url()===root&&r.status()===403,{timeout:8500})
    const removed=page.waitForResponse(r=>r.url()===root+'/participants/27'&&r.request().method()==='DELETE'&&r.ok(),{timeout:6500})
    const denied=player.waitForResponse(r=>r.url()===root&&r.status()===403,{timeout:8500})
    const attempted=[]
    player.on('request',req=>{if(req.url().startsWith(root+'/live'))attempted.push(req.url())})
    sheet.on('request',req=>{if(req.method()==='PATCH')attempted.push(req.url())})
    own.on('request',req=>{if(req.url().startsWith(root+'/live'))attempted.push(req.url())})
    await tap(page,279,642)
    await Promise.all([removed,denied,ownerDenied])
    await capture('peers-removed',1500)
    await shot('revoked')
    await sheet.screenshot({path:path.join(output,'peers-sheet-revoked.png')})
    const emptyBody=async tab=>{
      const pixels=await tab.screenshot({clip:{x:0,y:220,width:390,height:600}})
      return tab.evaluate(async base64=>{
        const img=new Image()
        img.src='data:image/png;base64,'+base64
        await img.decode()
        const canvas=document.createElement('canvas')
        canvas.width=img.width
        canvas.height=img.height
        const ctx=canvas.getContext('2d')
        ctx.drawImage(img,0,0)
        const rgba=ctx.getImageData(0,0,img.width,img.height).data
        let lit=0
        for(let i=0;i<rgba.length;i+=4)if(Math.max(rgba[i],rgba[i+1],rgba[i+2])>105)lit++
        return lit
      },pixels.toString('base64'))
    }
    assert.ok(await emptyBody(player)<20,'Player still sees the group')
    assert.ok(await emptyBody(sheet)<20,'Revoked sheet is still displayed')
    await own.screenshot({path:path.join(output,'peers-owner-after.png')})
    assert.ok(await emptyBody(own)>150,'The owner lost access to their own sheet')
    await player.waitForTimeout(1400)
    assert.deepEqual(attempted,[])
    await own.close()
    await sheet.close()
    assert.deepEqual(errors,[])
  }finally{await memberContext.close()}
}
