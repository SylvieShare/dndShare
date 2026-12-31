import assert from 'node:assert/strict'

export function configurePublicHealth(data,down,long=false){
  data.hero.userId=8
  data.hero.publicVisible=true
  if(down)Object.assign(data.hero.data.values.hp,{
    current:0,temp:2,ds_success:1,ds_failure:2,
    max:{base:26,bonuses:[{name:'Амулет',value:3,source:{sourceId:'abilities:magic',category:'item'}}]},
    history:[{kind:'level',className:'Бард',classLevel:1,level:1,gain:10}]
  })
  if(long){
    const hp=data.hero.data.values.hp
    hp.history=Array.from({length:20},(_,i)=>({kind:'level',level:i+1,classLevel:i+1,
      className:i%2?'Бард':'Странствующий хранитель древних сказаний',gain:1}))
    hp.max.bonuses[0].name='Амулет неугасающего пламени последнего рассвета'
  }
}

export async function masterSheetSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const long=process.argv.includes('--long-health')
  await page.setViewportSize({width:long?320:390,height:915})
  const base=url+'api/char/hero'
  const room=url+'api/sessions/table'
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  async function open(query) {
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===base&&r.ok())
    await page.goto(url+'#/char/hero'+query)
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1800)
  }
  await open('')
  await capture('master-public')
  const start=requests.length
  const healthArea=()=>page.screenshot({clip:{x:50,y:813,width:260,height:58}})
  const original=await healthArea()
  await tap(171,51)
  const down=process.argv.includes('--public-health')
  await capture(down?'public-health-down':'master-public-health')
  assert.ok(!original.equals(await healthArea()),'The HP button must open a viewer panel')
  if(down){
    const panel=()=>page.screenshot({clip:long?{x:16,y:218,width:287,height:232}:{x:84,y:612,width:273,height:245}})
    const closed=await panel(),details=await healthArea()
    await tap(long?246:310,550)
    await capture('public-health-history')
    assert.ok(!closed.equals(await panel()),'History must open in the read-only health panel')
    if(long){
      const footer=()=>page.screenshot({clip:{x:16,y:478,width:284,height:43}})
      const first=await panel(),total=await footer()
      await page.mouse.move(140,285)
      await page.mouse.wheel(0,3200)
      await capture('public-health-history-end',800)
      assert.ok(!first.equals(await panel()),'History did not scroll')
      assert.ok(total.equals(await footer()),'Total moved during scroll')
    }
    await page.keyboard.press('Escape')
    await page.waitForTimeout(500)
    assert.ok(closed.equals(await panel()) && details.equals(await healthArea()),'Escape should dismiss only history')
  }
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  assert.ok(original.equals(await healthArea()),'Closing the viewer panel must restore the sheet')
  assert.ok(requests.slice(start).every(row=>row.startsWith('GET ')))
  assert.ok(!requests.includes('GET /sessions/table'))
  if(down)return
  let revoked=false, checks=0
  await page.route(room,async route=>{
    checks++
    if (revoked) return route.fulfill({json:{session:{uuid:'table',name:'Игра',status:'active'},
      myRole:'player',participants:[{charUuid:'hero',canOpenSheet:true}]}})
    return route.continue()
  })
  await open('?session=table')
  await capture('master-sheet')
  assert.ok(checks>0)
  await tap(358,73)
  await page.waitForTimeout(500)
  await capture('master-settings')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(171,81)
  await capture('master-health')
  await tap(148,540)
  // Drop only the acknowledgement. The fixture has committed the change.
  const packets=[]
  await page.route(base+'/data',async route=>{
    packets.push(route.request().postData())
    if (packets.length===1) {
      const committed=await route.fetch()
      assert.ok(committed.ok())
      await route.abort()
    } else await route.continue()
  })
  await tap(70,754)
  await page.waitForTimeout(800)
  await page.keyboard.press('Escape')
  await capture('master-pending')
  await tap(27,85)
  await capture('master-exit')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  const write=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===base+'/data',{timeout:8500})
  await tap(336,25)
  const result=await write
  assert.equal(packets.length,2)
  assert.equal(packets[0],packets[1])
  assert.ok(result.ok())
  const event=result.request().postDataJSON().metadata[0].events[0]
  assert.equal(event.sessionUuid,'table')
  assert.equal(event.data.after.current,15)
  assert.ok(checks>=2)
  await capture('master-damage')
  await tap(171,81)
  await tap(148,540)
  revoked=true
  const deny=page.waitForResponse(r=>r.url()===room&&r.ok(),{timeout:8500})
  await tap(70,754)
  await deny
  await page.waitForTimeout(600)
  await capture('master-revoked')
  assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,2)
  assert.ok(!requests.includes('GET /char/hero/sessions'))
  const stored=await page.evaluate(async()=>{
    const read=req=>new Promise((resolve,reject)=>{
      req.onsuccess=()=>resolve(req.result)
      req.onerror=()=>reject(req.error)
    })
    const db=await read(indexedDB.open('dndshare-compose'))
    try {
      const records=db.transaction('records','readonly').objectStore('records')
      return await Promise.all(['sheet:hero','pending'].map(key=>read(records.get('account:7:'+key))))
    } finally {db.close()}
  })
  assert.ok(stored.every(value=>!value||!value.includes('hero')))
}
