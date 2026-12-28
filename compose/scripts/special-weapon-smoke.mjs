import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

export async function specialWeaponSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const target=process.argv.includes('--target-profile')
  const id=19
  const schema=JSON.parse(readFileSync(new URL('../../resources/items/item_19_shema.json',import.meta.url),'utf8'))
  const keys=target?['weapon','weapon_bonus_transfer','selected_target']:['weapon_uses']
  await page.route(url+'api/suggest/16',route=>route.fulfill({json:{items:[{id:2,typeId:16,value:'Ловкость'}]}}))
  await page.route(url+'api/item-types**',async route=>{
    const response=await route.fetch()
    const json=await response.json()
    json.types=json.types.filter(t=>t.id!==id)
    json.types.push({id,name:'Магические предметы',countItems:1,fields:schema.filter(f=>keys.includes(f.key))})
    await route.fulfill({response,json})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/'+id)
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
  async function bottom() {
    await page.mouse.move(160,520)
    await page.mouse.wheel(0,2000)
    await page.waitForTimeout(1000)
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
  if (target) {
    await tap(96,607,'Страж')
    await tap(317,668)
    await tap(96,561,'2')
    await tap(315,244)
    await tap(315,814)
    await tap(345,754)
    await bottom()
    await capture('weapon-transfer')
    await tap(346,815)
    await bottom()
    await tap(341,350)
    await tap(341,478)
    await capture('weapon-target')
    await tap(344,815)
    await bottom()
    await tap(321,884)
    assert.ok(requests.every(r=>r.startsWith('GET ')))
    await tap(177,585)
    await tap(316,766)
    await capture('weapon-damage-type')
    await tap(83,866)
    await capture('weapon-extra')
    const data=await save()
    assert.equal(data.weapon.magic_bonus,2)
    assert.equal(data.weapon_bonus_transfer.title,'Перенести в защиту')
    assert.deepEqual(data.selected_target.damage,{dice:'d8',dice_count:1,damage_type:5})
    assert.equal(data.selected_target.duration_dawns,7)
    assert.equal(data.selected_target.cooldown_dawns,1)
    assert.equal(data.selected_target.attack_advantage,true)
    assert.equal(data.selected_target.other_weapons_disadvantage,true)
    return
  }
  await tap(97,752,'Молния')
  await tap(315,816)
  await tap(79,813)
  await tap(97,367,'Бросок')
  await tap(350,809)
  await bottom()
  await tap(321,884)
  assert.ok(requests.every(r=>r.startsWith('GET ')))
  await tap(321,653)
  await tap(107,707)
  await bottom()
  await tap(321,325)
  await tap(87,428)
  await tap(345,518)
  await tap(346,460)
  await page.mouse.wheel(0,-320)
  await page.waitForTimeout(1000)
  await tap(97,93,'Линия')
  await capture('weapon-step')
  await bottom()
  await capture('weapon-line')
  const data=await save()
  const use=data.weapon_uses[0]
  assert.equal(use.key,'brosok')
  assert.equal(use.resource_cost,0)
  assert.deepEqual(use.steps,[{title:'Линия',key:'liniya',kind:'damage',dice:'d6',dice_count:1,
    damage_type:5,save:{ability:2,dc:13,half:true},area:{shape:'line',width_ft:5}}])
}
