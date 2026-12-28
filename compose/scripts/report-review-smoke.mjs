import assert from 'node:assert/strict'

export async function reportReviewSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const api=url+'api/'
  const submit=api+'error-reports'
  const reports=api+'admin-panel/error-reports'
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(460)}
  const decisions=[]
  const shots=[]
  const bodies=[]
  const row={id:201,userLogin:'Ирина',description:'Снимок области',pageUrl:'/maps',
    element:{client:'android',platform:'mobile',selector:'map',point:{x:120,y:200},viewport:{width:390,height:915}},
    status:'RESOLVED',hasViewportScreenshot:true,createdAt:'2026-12-10T09:00:00Z',resolution:'Проверено'}
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/maps')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1650)
  const screen=await page.screenshot()
  await page.route(submit,async route=>{
    bodies.push(route.request().postDataJSON())
    await route.fulfill({status:bodies.length===1?503:201,json:{id:201}})
  })
  for(const [path,status] of [['error-report-review/reports/201/archive','ARCHIVED'],['admin-panel/error-reports/201/reopen','OPEN']]){
    await page.route(api+path,route=>{
      assert.equal(route.request().method(),'POST')
      decisions.push(status)
      row.status=status
      return route.fulfill({status:200,json:{}})
    })
  }
  await page.route(reports+'?*',route=>route.fulfill({json:{reports:[row]}}))
  await page.route(reports+'/201/viewport-screenshot',route=>{
    shots.push(route.request().url())
    return route.fulfill({contentType:'image/png',body:screen,headers:{'cache-control':'no-store'}})
  })
  const touch=await page.context().newCDPSession(page)
  const points=[{id:1,x:80,y:390},{id:2,x:143,y:415},{id:3,x:209,y:415},{id:4,x:285,y:390}]
  await touch.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:points})
  await page.waitForTimeout(170)
  await touch.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]})
  await capture('report-review-gesture',450)
  assert.equal(bodies.length,0)
  await page.waitForTimeout(500)
  await tap(144,301)
  await capture('report-review-preview',1150)
  await tap(130,460)
  await capture('report-review-no-image')
  assert.equal(bodies.length,0)
  await tap(105,485)
  await page.keyboard.type('No screenshot',{delay:30})
  await tap(268,599)
  await capture('report-review-retry')
  assert.equal(bodies.length,1)
  assert.equal(bodies[0].description,'No screenshot')
  assert.ok(!('screenshot' in bodies[0])&&!('viewportScreenshot' in bodies[0]))
  await tap(270,621)
  await capture('report-review-submitted')
  assert.equal(bodies.length,2)
  assert.deepEqual(bodies[0],bodies[1])
  await tap(278,500)
  await page.goto(url+'#/admin?tab=error-reports')
  await page.waitForTimeout(1000)
  assert.equal(shots.length,0)
  await tap(314,324)
  await capture('report-review-card')
  assert.equal(shots.length,1)
  await tap(196,613)
  await capture('report-review-viewer')
  await tap(278,703)
  await capture('report-review-zoom')
  await tap(290,777)
  await tap(64,854)
  await capture('report-review-archive')
  assert.deepEqual(decisions,[])
  await tap(257,497)
  await capture('report-review-archived')
  assert.deepEqual(decisions,['ARCHIVED'])
  await tap(77,855)
  assert.deepEqual(decisions,['ARCHIVED'])
  await tap(262,498)
  await capture('report-review-reopened')
  assert.deepEqual(decisions,['ARCHIVED','OPEN'])
  assert.equal(shots.length,1)
  await tap(96,779)
  await capture('report-review-details')
  assert.ok(!requests.some(r=>r.startsWith('DELETE /admin-panel/error-reports/')))
  await touch.detach()
}
