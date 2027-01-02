import assert from 'node:assert/strict'

export async function encounterOrderSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/sessions/table/encounter'
  const rolls=[]
  page.on('request',req=>{
    if(req.url()===url+'api/sessions/table/events'&&req.method()==='POST')rolls.push(req.postDataJSON())
  })
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const drag=async(x,y,tx,ty,name,escape=false)=>{
    await page.mouse.move(x,y)
    await page.mouse.down()
    await page.waitForTimeout(510)
    await page.mouse.move(tx,ty,{steps:12})
    await capture(name,280)
    if(escape)await page.keyboard.press('Escape')
    await page.mouse.up()
    await page.waitForTimeout(720)
  }
  await page.setViewportSize({width:390,height:915})
  const read=page.waitForResponse(r=>r.url()===endpoint&&r.ok())
  await page.goto(url+'#/sessions/table?view=combat')
  try { await read } catch(error) {
    await capture('order-load-failure')
    console.error(requests.slice(-18),await page.url())
    throw error
  }
  await capture('order-before',1600)
  async function titlePoint(name) {
    const row=page.getByRole('button',{name:new RegExp('^'+name+',')}).first()
    await row.waitFor({timeout:8000})
    const bounds=await row.boundingBox()
    assert.ok(bounds,'No scene row for '+name)
    return [bounds.x+148,bounds.y+25]
  }
  const [touchX,foxY]=await titlePoint('Лиса')
  const [,wolfY]=await titlePoint('Волк')
  const client=await page.context().newCDPSession(page)
  const touch=(type,y)=>client.send('Input.dispatchTouchEvent',{type,touchPoints:type==='touchEnd'?[]:[{x:touchX,y}]})
  await touch('touchStart',foxY)
  await page.waitForTimeout(510)
  for(let i=1;i<=9;i++){
    await touch('touchMove',foxY+(wolfY-foxY)*i/9)
    await page.waitForTimeout(20)
  }
  await capture('order-drag',170)
  await touch('touchEnd')
  await page.waitForTimeout(900)
  await capture('order-after')
  const writes=()=>requests.filter(v=>v==='PATCH /sessions/table/encounter').length
  const scene=async()=>await (await page.request.get(endpoint)).json()
  const swapped=await scene()
  assert.equal(swapped.data.turnIndex,2)
  assert.equal(swapped.data.round,3)
  assert.equal(swapped.data.combatants.find(row=>row.uid==='actor-2').tieBreak,0)
  assert.equal(swapped.data.combatants.find(row=>row.uid==='actor-1').tieBreak,1)
  assert.equal(writes(),1)
  const movedFox=await titlePoint('Лиса')
  await drag(...movedFox,...await titlePoint('Грифон'),'order-invalid')
  await drag(...movedFox,163,717,'order-cancel',true)
  assert.equal(writes(),1)
  await drag(...movedFox,135,204,'order-to-pack')
  await capture('order-packed')
  const packed=await scene()
  assert.equal(packed.data.turnIndex,1)
  const fox=packed.data.combatants.find(row=>row.uid==='actor-2')
  assert.equal(fox.position,'reserve')
  assert.equal(fox.reserveTabId,'pack')
  assert.equal(fox.hpCurrent,15)
  await tap(144,331)
  await tap(122,389)
  await capture('order-pack')
  await drag(164,510,62,203,'order-return')
  const returned=(await scene()).data
  const back=returned.combatants.find(row=>row.uid==='actor-2')
  assert.equal(back.position,'combat')
  assert.equal(back.reserveTabId,'pack')
  assert.ok(Number.isInteger(back.initiative))
  assert.equal(returned.combatants.filter(r=>r.uid==='actor-2').length,1)
  const order=returned.combatants.filter(r=>r.position==='combat'&&r.hpCurrent>0)
    .sort((a,b)=>b.initiative-a.initiative||a.tieBreak-b.tieBreak)
  assert.equal(order[returned.turnIndex].uid,'actor-1')
  assert.equal(writes(),3)
  assert.equal(rolls.length,1)
  assert.equal(rolls[0].data.kind,'initiative')
  assert.equal(rolls[0].data.sheetInitiative,undefined)
  assert.equal(rolls[0].data.npcActor.uid,back.uid)
  assert.equal(rolls[0].data.result.total,back.initiative)
  await tap(50,331)
  for(const [name,width,height] of [['fold',710,845],['desktop',1440,940]]) {
    await page.setViewportSize({width,height})
    await capture('order-'+name,1250)
  }
  await drag(576,226,161,339,'order-desktop-drop')
  const afterDrop=(await scene()).data
  assert.equal(writes(),4)
  assert.equal(afterDrop.combatants.find(row=>row.uid===order[0].uid).position,'reserve')
  assert.equal(afterDrop.combatants.find(row=>row.uid===order[0].uid).reserveTabId,'pack')
  await capture('order-desktop-dropped')
  await page.setViewportSize({width:390,height:660})
  await page.waitForTimeout(890)
  await page.mouse.move(150,475)
  await capture('order-narrowed',900)
  const clip={x:22,y:229,width:317,height:128}
  await capture('order-pre-scroll',500)
  const beforeScroll=await page.screenshot({clip})
  await touch('touchStart',455)
  await page.waitForTimeout(64)
  for(let i=1;i<=9;i++){
    await touch('touchMove',455-18*i)
    await page.waitForTimeout(18)
  }
  await capture('order-during-scroll',120)
  await touch('touchEnd')
  await capture('order-scroll',800)
  const changed=!beforeScroll.equals(await page.screenshot({clip}))
  await page.mouse.move(155,475)
  await page.mouse.wheel(0,200)
  await capture('order-wheel',640)
  assert.ok(changed)
  assert.equal(writes(),4)
  await client.detach()
  await page.setViewportSize({width:1440,height:940})
  const last=requests.length
  await page.goto(url+'#/screen/SHOW')
  await capture('order-screen',1750)
  assert.ok(requests.slice(last).includes('GET /public/sessions/SHOW/encounter'))
  assert.ok(!requests.slice(last).some(path=>path.includes('/sessions/table/encounter')))

}
