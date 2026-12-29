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
  await page.goto(url + '#/char/hero?tab=abilities')
  await page.reload()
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
}
