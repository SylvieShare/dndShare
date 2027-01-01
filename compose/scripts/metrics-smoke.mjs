import assert from 'node:assert/strict'

// Fixed coordinates target the synthetic D&D character on the local phone layout.
export async function metricsSmoke(page, url, capture, requests) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  await page.setViewportSize({width: 390, height: 915})
  // A hash change on the booting home page can race its initial redirect.
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===url+'api/char/hero/sessions' && r.ok())
  await page.goto(url + '#/char/hero')
  await ready
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2000)
  async function tap(x, y) {
    await page.mouse.click(x, y)
    await page.waitForTimeout(550)
  }
  const writes = () => requests.filter(row => row === 'PATCH /char/hero/data').length
  const endpoint = url + 'api/char/hero/data'
  async function save(field) {
    const sent = page.waitForResponse(r => r.url() === endpoint && r.request().method() === 'PATCH', {timeout: 8500})
    await tap(310, 884)
    const response = await sent
    assert.ok(response.ok())
    const [patch] = response.request().postDataJSON().patches
    assert.deepEqual(patch.path, ['values', field])
    await page.waitForTimeout(750)
    return patch.value
  }
  const initial = writes()
  await tap(99, 109)
  await tap(344, 739)
  await tap(210, 884)
  assert.equal(writes(), initial, 'Cancelling a speed edit wrote to the sheet')

  await tap(32, 109)
  await tap(311, 805)
  await tap(85, 802)
  await page.keyboard.type('Ward')
  await tap(290, 802)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('2')
  await capture('metrics-armor')
  assert.deepEqual((await save('armor')).bonuses, [{name: 'Ward', value: 2}])

  await tap(99, 109)
  await tap(344, 739)
  assert.equal((await save('speed')).base, 1)
  await tap(159, 109)
  await tap(338, 665)
  assert.equal((await save('initiative')).use_dex, true)
  await tap(225, 109)
  await capture('metrics-proficiency')
  await tap(180, 805)
  await capture('metrics-proficiency-roll')
  const posted=page.waitForResponse(r=>r.url()===url+'api/char/hero/dice-roll'&&r.ok(),{timeout:8000})
  await tap(290, 360)
  const {prepared} = (await posted).request().postDataJSON()
  assert.equal(prepared.request.kind, 'ability_check')
  assert.equal(prepared.request.eventData.sheetProficiency, true)
  assert.equal(prepared.flat, 2)
  assert.equal(writes(), initial + 3)
  await tap(225, 109)
  await tap(335, 610)
  assert.equal((await save('prof_bonus')).auto, false)

  await tap(291, 109)
  await tap(214, 261)
  await capture('metrics-dice')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(356, 109)
  await capture('metrics-condition-picker')
  await tap(316, 672)
  await capture('metrics-condition-books')
  // Select the last row, then restrict to the other book. The same position
  // must now select its only result and keep the hidden choice intact.
  await tap(170, 804)
  await tap(70, 688)
  await capture('metrics-condition-filtered')
  await tap(170, 804)
  assert.equal(writes(), initial + 4)
  const states = await save('states')
  assert.deepEqual(states.map(row => row.effect_id).sort(), [190, 191])
  await tap(356, 109)
  await capture('metrics-active')
  for(const [x,name] of [[99,'speed'],[159,'initiative']]){
    await page.keyboard.press('Escape')
    await page.waitForTimeout(600)
    await tap(x,109)
    await capture('metrics-'+name+'-sources')
  }
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(355, 36)
  await capture('metrics-source-menu')
  await tap(169, 271)
  await capture('metrics-sources')
  await tap(343, 756)
  await tap(344, 674)
  await capture('metrics-source-selection')
  await tap(193, 654)
  assert.equal(writes(), initial + 5)
  const saved = page.waitForResponse(r => r.url() === endpoint && r.request().method() === 'PATCH', {timeout: 8500})
  await tap(306, 882)
  const result = await saved
  assert.ok(result.ok())
  const patches = result.request().postDataJSON().patches
  assert.equal(patches.length, 1)
  assert.deepEqual(patches[0].path, ['settings'])
  assert.deepEqual(patches[0].value.contentSources, {mode:'selected', ids:[2], allowLegacy:true})
  const hero = await (await page.request.get(url+'api/char/hero')).json()
  const data = (hero.char ?? hero.character ?? hero).data
  assert.deepEqual(data.settings.contentSources, patches[0].value.contentSources)
  assert.deepEqual(data.values.states.map(row => row.effect_id).sort(), [190, 191])
  assert.equal(writes(), initial + 6)
}

// A nullable magic reference must render exactly like a missing reference.
// Compare both to a sheet without equipment to avoid two identical empty views.
export async function equipmentSourceSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const browser=page.context().browser()
  async function visit(tab,mode){
    await tab.setViewportSize({width:390,height:915})
    if(mode!=='nullable')await tab.route(url+'api/char/hero',async route=>{
      const response=await route.fetch()
      const json=await response.json()
      const items=json.data.values.items
      if(mode==='empty') {
        items.equipped=[]
        items.sections=[]
      } else {
        for(const row of [...items.equipped,...items.sections[0].items])delete row.magic_item_id
      }
      await route.fulfill({response,json})
    })
    await tab.goto('about:blank')
    const ready=tab.waitForResponse(r=>r.url()===url+'api/char/hero/sessions' && r.ok())
    await tab.goto(url+'#/char/hero')
    await ready
    await tab.waitForSelector('canvas')
    await tab.waitForTimeout(2600)
    return {
      hp:await tab.screenshot({clip:{x:166,y:38,width:53,height:22}}),
      armor:await tab.screenshot({clip:{x:32,y:92,width:28,height:26}}),
    }
  }
  const reference=await visit(page,'nullable')
  await capture('equipment-source')
  for(const mode of ['absent','empty']){
    const control=await browser.newPage({locale:'ru-RU',serviceWorkers:'block'})
    try{
      const current=await visit(control,mode)
      for(const field of ['hp','armor'])assert.equal(reference[field].equals(current[field]),mode==='absent',mode+' '+field)
    }finally{await control.close()}
  }
  await page.mouse.click(32,109)
  await capture('equipment-source-armor',650)
  assert.ok(!requests.some(r=>r.startsWith('PATCH /char/hero/data')))
}

export const configureEquipmentSource=({hero,items})=>{
  const values=hero.data.values
  values.items.equipped=[{uid:'mail',item_id:230,magic_item_id:null,count:1}]
  const charm=items.find(item=>item.id===231)
  Object.assign(charm.data,{activation:'carried',attunement:'none',
    hp_bonuses:[{base:3},{base:5,activation:'equipped'}]})
  for(const [index,params] of [{},{creation:{expired:true}},{magic:{lost:true}}].entries()){
    const uid='charm-'+index
    values.items.sections[0].slots[uid]=index+2
    values.items.sections[0].items.push({uid,item_id:231,magic_item_id:null,count:1,params})
  }
}
