import assert from 'node:assert/strict'

// Focus moves to the palette popup. The selection must survive the round trip.
export async function richSheetSmoke(page, url, capture) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  await page.setViewportSize({width:390, height:915})
  const endpoint = url + 'api/char/hero'
  const original = await (await page.request.get(endpoint)).json()
  const actions = [
    {uid:'journal',title:'Сделать запись',action_type:'free',
      description:'<p><strong>Летопись</strong> — запиши <em>имя</em> и цвет печати. Если печать разбита, отметь это в дневнике и предупреди остальных.</p><ul><li>Проверь карту</li><li>Открой <a href="/handbook/item/54">справочник</a></li></ul>'},
    {uid:'simple',title:'Привал',description:'Найти безопасное место',action_type:'free'},
  ]
  const seed = await page.request.patch(endpoint + '/data', {data:{
    baseVersion:original.version, mutationId:'ef47ef89-4e31-4cff-beeb-3f74fe7a46ee',
    patches:[{op:'set',path:['values','actions'],value:actions}],
  }})
  assert.ok(seed.ok())
  await page.goto('about:blank')
  await page.goto(url + '#/char/hero?tab=abilities')
  await page.waitForSelector('canvas')
  await page.waitForTimeout(3800)
  async function tap(x, y) {
    await page.mouse.click(x, y)
    await page.waitForTimeout(550)
  }
  await capture('rich-sheet-start')
  await tap(144, 535)
  await tap(125, 660)
  await page.keyboard.press('Control+a')
  await page.waitForTimeout(300)
  await tap(250, 570)
  await tap(114, 627)
  await capture('rich-sheet-inline')
  const saved = page.waitForResponse(r => r.url() === endpoint + '/data' && r.request().method() === 'PATCH', {timeout:8000})
  await tap(315, 762)
  assert.ok((await saved).ok())
  const updated = await (await page.request.get(endpoint)).json()
  assert.deepEqual(updated.data.values.actions[0], actions[0])
  assert.match(updated.data.values.actions[1].description, /#68b9ff[^>]*>Найти безопасное место<\/span>/)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('rich-sheet-saved', 3000)

  // Both anchors render the same word. A text-only diff deletes the second
  // target even though the reader selected the first one.
  const link=id=>'<a href="/handbook/item/'+id+'">Посох</a>'
  const linked={...actions[1],description:'<p>'+link(12)+link(54)+' в сумке</p>'}
  const seeded=await page.request.patch(endpoint+'/data',{data:{
    baseVersion:updated.version,mutationId:'e24088dc-de14-4253-94fc-26d6d3b20d61',
    patches:[{op:'set',path:['values','actions'],value:[actions[0],linked]}],
  }})
  assert.ok(seeded.ok())
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('rich-sheet-links',3200)
  await tap(158,535)
  await tap(56,655)
  await page.keyboard.down('Shift')
  for(let i=0;i<5;i++)await page.keyboard.press('ArrowRight',{delay:80})
  await page.keyboard.up('Shift')
  await capture('rich-sheet-selected-link',350)
  await page.keyboard.press('Backspace')
  await capture('rich-sheet-remaining-link',550)
  const write=page.waitForResponse(r=>r.url()===endpoint+'/data' && r.request().method()==='PATCH',{timeout:8000})
  await tap(318,808)
  assert.ok((await write).ok())
  const final=await (await page.request.get(endpoint)).json()
  assert.equal(final.data.values.actions[1].description,'<p>'+link(54)+' в сумке</p>')
  assert.deepEqual(final.data.values.actions[0],actions[0])

  const table='<table><tbody><tr><td><p>Клинок</p><p>Огонь</p></td><td><p>'+link(54)+'</p></td></tr></tbody></table>'
  const row={...actions[1],description:table}
  const fixture=await page.request.patch(endpoint+'/data',{data:{
    baseVersion:final.version,mutationId:'333f52c9-c3ce-40a9-bcc7-92bcc0869947',
    patches:[{op:'set',path:['values','actions'],value:[row]}],
  }})
  assert.ok(fixture.ok())
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('rich-sheet-table',3200)
  await tap(86,357)
  await tap(343,349)
  await tap(242,568)
  await tap(319,672)
  await capture('rich-sheet-cell')
  await tap(110,762)
  await page.keyboard.insertText(' +2')
  await page.waitForTimeout(380)
  async function undoRedo(x,y,redoX,clip){
    const changed=await page.screenshot({clip})
    await tap(x,y)
    assert.ok(!changed.equals(await page.screenshot({clip})),'Undo left the edited paragraph unchanged at '+y)
    await tap(redoX,y)
    assert.ok(changed.equals(await page.screenshot({clip})),'Redo did not restore the paragraph at '+y)
  }
  await undoRedo(75,686,112,{x:34,y:751,width:62,height:21})
  await tap(319,882)
  await tap(330,883)
  await undoRedo(63,814,150,{x:34,y:643,width:110,height:22})
  await tap(317,884)
  await undoRedo(83,695,171,{x:52,y:524,width:110,height:22})
  await capture('rich-sheet-table-edited')
  assert.equal((await (await page.request.get(endpoint)).json()).version,final.version+1)
  const tableWrite=page.waitForResponse(r=>r.url()===endpoint+'/data' && r.request().method()==='PATCH',{timeout:8000})
  await tap(326,800)
  assert.ok((await tableWrite).ok())
  const confirmed=await (await page.request.get(endpoint)).json()
  assert.equal(confirmed.version,final.version+2)
  assert.deepEqual(confirmed.data.values.actions,[{...row,description:table.replace('Огонь','Огонь +2')}])
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('rich-sheet-table-saved',3000)

  const quote='<blockquote><p>Клинок оставили в зале.</p><blockquote><p>Проверь дверь</p></blockquote>'+
    '<p>Возьми <a href="/handbook/item/54">посох</a>.</p></blockquote>'
  const quoted={...row,description:quote}
  const nested=await page.request.patch(endpoint+'/data',{data:{
    baseVersion:confirmed.version,mutationId:'f77667df-ac26-40b5-a3df-14d9c3dff295',
    patches:[{op:'set',path:['values','actions'],value:[quoted]}],
  }})
  assert.ok(nested.ok())
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('rich-sheet-quotes',3100)
  await tap(95,354)
  await tap(343,342)
  await tap(240,566)
  await capture('rich-sheet-quote-blocks')
  await tap(241,546)
  await tap(266,734)
  await page.keyboard.insertText('!')
  await page.waitForTimeout(350)
  for(let i=0;i<3;i++)await tap(314,881)
  assert.equal((await (await page.request.get(endpoint)).json()).version,confirmed.version+1)
  const savedQuote=page.waitForResponse(r=>r.url()===endpoint+'/data' && r.request().method()==='PATCH',{timeout:8000})
  await tap(323,804)
  assert.ok((await savedQuote).ok())
  const last=await (await page.request.get(endpoint)).json()
  assert.equal(last.version,confirmed.version+2)
  assert.deepEqual(last.data.values.actions,[{...quoted,description:quote.replace('дверь','дверь!')}])
  await capture('rich-sheet-quote-saved')

  const paired='<p>Взять '+link(12)+', вернуть <strong>'+link(54)+'</strong> в зал</p>'
  const pair={...row,description:paired}
  const pairSeed=await page.request.patch(endpoint+'/data',{data:{
    baseVersion:last.version,mutationId:'f77667df-ac26-40b5-a3df-14d9c3dff296',
    patches:[{op:'set',path:['values','actions'],value:[pair]}],
  }})
  assert.ok(pairSeed.ok())
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('rich-sheet-targets',3000)
  await tap(55,352)
  const region=()=>page.screenshot({clip:{x:60,y:500,width:185,height:31}})
  const closed=await region()
  await page.mouse.move(128,472)
  await page.mouse.down()
  await page.mouse.move(210,472,{steps:10})
  await page.mouse.up()
  await page.waitForTimeout(500)
  assert.ok(closed.equals(await region()),'A drag opened the insertion menu')
  for(let i=0;i<2;i++){
    await tap(128,472)
    await capture('rich-sheet-node-menu')
    assert.ok(!closed.equals(await region()),'A tap did not open the menu')
    await page.keyboard.press('Escape')
    await page.waitForTimeout(500)
    assert.ok(closed.equals(await region()),'Escape did not dismiss the menu')
  }
  await tap(63,575)
  await capture('rich-sheet-picker')
  await tap(146,724)
  await capture('rich-sheet-second')
  await tap(213,578)
  await capture('rich-sheet-second-menu')
  await tap(144,736)
  await tap(164,810)
  await page.keyboard.press('Control+a')
  await page.waitForTimeout(220)
  await page.keyboard.insertText('/handbook/item/232')
  await page.waitForTimeout(400)
  await tap(313,886)
  const targetWrite=page.waitForResponse(r=>r.url()===endpoint+'/data' && r.request().method()==='PATCH',{timeout:8000})
  await tap(329,626)
  assert.ok((await targetWrite).ok())
  const modified=await (await page.request.get(endpoint)).json()
  assert.equal(modified.version,last.version+2)
  assert.deepEqual(modified.data.values.actions,[{...pair,description:paired.replace(link(54),link(232))}])
}
