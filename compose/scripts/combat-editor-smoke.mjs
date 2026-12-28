import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

export async function combatEditorSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const schema=JSON.parse(readFileSync(new URL('../../resources/items/item_3_shema.json',import.meta.url),'utf8'))
  const group=process.argv.includes('--trigger-profile')?'roll_triggers':
    process.argv.includes('--defense-profile')?'defenses':'weapon_damage'
  let withPanel=false
  await page.route(url+'api/item-types**',async route=>{
    const response=await route.fetch()
    const json=await response.json()
    json.types.find(t=>t.id===3).fields=schema.filter(f=>f.key===group || withPanel && f.key==="sheet_widgets")
    await route.fulfill({response,json})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/3')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2000)
  async function tap(x,y,text) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(500)
    if (text) {
      await page.keyboard.insertText(text)
      await page.waitForTimeout(450)
    }
  }
  async function save() {
    assert.ok(requests.every(r=>r.startsWith('GET ')))
    const sent=page.waitForResponse(r=>creationResponse(r,url),{timeout:8500})
    await tap(321,884)
    const result=await sent
    assert.ok(result.ok())
    return result.request().postDataJSON().data
  }
  await tap(346,94)
  await tap(97,752,'Тест')
  await tap(315,816)
  await tap(79,813)
  if (group==='roll_triggers') {
    await capture('combat-trigger-start')
    await tap(80,489)
    await tap(267,489)
    await capture('combat-trigger')
    const data=await save()
    assert.deepEqual(data.roll_triggers,[{event:'natural_one',action:'reroll',level:1,scopes:['ability_check','attack']}])
    return
  }
  if (group==='defenses') {
    await tap(321,884)
    assert.ok(requests.every(r=>r.startsWith('GET ')))
    await tap(318,606)
    await capture('combat-defense-options')
    await tap(80,703)
    await capture('combat-defense')
    const data=await save()
    assert.deepEqual(data.defenses,[{kind:'resistance',level:1,damage_type:5}])
    return
  }
  await tap(108,368,'Искра')
  await page.mouse.move(160,520)
  await page.mouse.wheel(0,440)
  await capture('combat-weapon',1300)
  await tap(121,423)
  await tap(342,530)
  await page.mouse.wheel(0,2000)
  await capture('combat-scaled',1200)
  const data=await save()
  assert.deepEqual(data.weapon_damage,[{key:'iskra',label:'Искра',weapon_kind:'any',double_on_critical:true,
    dice:'d6',level:1,dice_count_level_divisor:2,dice_count_rounding:'up'}])
  await page.waitForURL(url+'#/handbook/objects/3?item=117&sourceVersionId=1',{timeout:5500})
  await page.waitForTimeout(1000)
  // Expose the related section when reopening the saved rule.
  withPanel=true
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1800)
  await tap(325,887)
  await capture('combat-reopened')
  await tap(325,698)
  await tap(82,698)
  await tap(135,612,'Заряд')
  await tap(320,795)
  await capture('combat-widget-source')
  await tap(126,681)
  await page.mouse.move(160,520)
  await page.mouse.wheel(0,350)
  await page.waitForTimeout(1200)
  await tap(310,534)
  await capture('combat-widget-options')
  await tap(86,681)
  await capture('combat-widget')
  const sent=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url().split('?')[0]===url+'api/items/117',{timeout:8500})
  await tap(320,884)
  const result=await sent
  assert.ok(result.ok())
  const updated=result.request().postDataJSON().data
  assert.deepEqual(updated.weapon_damage,data.weapon_damage)
  assert.equal(updated.sheet_widgets[0].weapon_damage_key,'iskra')
  assert.equal(updated.sheet_widgets[0].value_source,'weapon_damage')
}
