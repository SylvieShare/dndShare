import assert from 'node:assert/strict'

// Read the bottom edge of the actual 390x915 canvas. The purple lifetime bar
// contracts while the surface stays visible. Never infer dismissal from time alone.
async function noticeEdge(page,y=895,height=9){
  const shot=await page.screenshot({clip:{x:24,y,width:342,height}})
  return page.evaluate(async data=>{
    const image=new Image()
    image.src='data:image/png;base64,'+data
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const ctx=canvas.getContext('2d')
    ctx.drawImage(image,0,0)
    const pixels=ctx.getImageData(0,0,image.width,image.height).data
    let bar=0,surface=0
    for(let y=0;y<image.height;y++){
      let tint=0,paint=0
      for(let x=0;x<image.width;x++){
        const i=(y*image.width+x)*4
        const r=pixels[i],g=pixels[i+1],b=pixels[i+2]
        if(b>160 && b-g>40 && b-r>30)tint++
        if(g>40 && g<105 && Math.abs(r-g)<12)paint++
      }
      bar=Math.max(bar,tint)
      surface=Math.max(surface,paint)
    }
    return {bar,surface}
  },shot.toString('base64'))
}

async function checkNoticeTimer(page,capture){
  await page.mouse.move(90,842)
  await page.waitForTimeout(300)
  const first=await noticeEdge(page)
  assert.ok(first.bar>180 && first.surface>300,JSON.stringify(first))
  await page.waitForTimeout(1100)
  const paused=await noticeEdge(page)
  assert.ok(Math.abs(paused.bar-first.bar)<5,'Timer moved while hovering '+JSON.stringify({first,paused}))
  await page.mouse.move(5,500)
  await page.waitForTimeout(1300)
  const running=await noticeEdge(page)
  assert.ok(running.bar<paused.bar-25 && running.surface>300,JSON.stringify({paused,running}))
  await page.waitForTimeout(5400)
  const closed=await noticeEdge(page)
  assert.ok(closed.surface<20 && closed.bar===0,JSON.stringify(closed))
  await capture('sheet-roll-expired',100)
  console.log('Roll timer hovered, resumed and expired',{first,paused,running,closed})
}

async function checkNoticeSwipe(page,capture,tap){
  assert.ok((await noticeEdge(page)).surface>300)
  for(const distance of [52,210]){
    await page.mouse.move(70,848)
    await page.mouse.down()
    await page.mouse.move(70+distance,848,{steps:10})
    await page.mouse.up()
    await page.waitForTimeout(850)
    const edge=await noticeEdge(page)
    if(distance===52){
      assert.ok(edge.surface>300,'Short drag dismissed notice '+JSON.stringify(edge))
      await tap(150,430)
      await tap(330,883)
      await capture('sheet-roll-pair',350)
      const upper=await noticeEdge(page,755,36)
      assert.ok(upper.surface>300 && upper.bar>30,'Missing earlier result '+JSON.stringify(upper))
      assert.ok((await noticeEdge(page)).bar>150,'Missing newer result')
      await tap(354,700)
      assert.equal((await noticeEdge(page,755,36)).bar,0,'Earlier result remained visible')
      assert.ok((await noticeEdge(page)).surface>300,'Closing one result closed both')
    }else assert.ok(edge.surface<20 && edge.bar===0,'Long swipe did not dismiss '+JSON.stringify(edge))
  }
  await capture('sheet-roll-swiped',100)
}

// Fixed synthetic party. Session receipts are served exclusively by the loopback fixture.
export async function rollSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const memberships=url+'api/char/hero/sessions'
  // Initial membership loading is not a roll preflight. Wait for its actual response.
  const initial=page.waitForResponse(r=>r.url()===memberships && r.ok(),{timeout:15000})
  await page.goto(url+'#/char/hero')
  await (await initial).finished()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(650)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(450)
  }
  let offline=false, preflights=0
  await page.route(memberships, route => {
    preflights++
    return offline ? route.abort('internetdisconnected') : route.continue()
  })
  const first=requests.length
  await tap(111,178)
  await capture('sheet-base-actions')
  await tap(150,430)
  await tap(175,807)
  await capture('sheet-roll-options')
  assert.ok(!requests.slice(first).some(r=>r.startsWith('POST ')))
  assert.equal(preflights,0,'Opening the neighbour must not start a roll')
  const pending=page.waitForResponse(r=>r.request().method()==='POST' &&
    r.url()===url+'api/char/hero/dice-roll',{timeout:8500})
  await tap(330,883)
  const response=await pending
  assert.ok(response.ok())
  assert.equal(preflights,1)
  const body=response.request().postDataJSON()
  assert.equal(body.sessionUuid,'table')
  assert.equal(body.prepared.request.kind,'attack')
  assert.equal(body.prepared.mode,'advantage')
  assert.equal(body.prepared.flat,1)
  assert.ok(body.clientActionId)
  assert.equal((await response.json()).roll.total,15)
  await capture('sheet-roll-result')
  await checkNoticeTimer(page,capture)
  await tap(150,430)
  offline=true
  await tap(330,883)
  await capture('sheet-local-roll')
  await checkNoticeSwipe(page,capture,tap)
  assert.equal(preflights,3)
  await page.unroute(memberships)
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),['POST /char/hero/dice-roll'])
  await page.reload()
  await page.waitForSelector('canvas')
}
