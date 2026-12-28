import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

export async function stockEditorSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const full=process.argv.includes('--magic-layout')
  const potion=process.argv.includes('--potion-profile')
  const id=potion?10:19
  const schema=JSON.parse(readFileSync(new URL('../../resources/items/item_'+id+'_shema.json',import.meta.url),'utf8'))
  const keys=potion?['usable']:['max_use','max_use_stat','max_use_level_multiplier','manual_size','initial_charges',
    'dawn_recovery','last_charge','confirmed_uses','activation','attunement']
  await page.route(url+'api/item-types**',async route=>{
    const response=await route.fetch()
    const json=await response.json()
    json.types=json.types.filter(t=>t.id!==id)
    json.types.push({id,name:potion?'Зелья':'Магические предметы',countItems:1,fields:full?schema:schema.filter(f=>keys.includes(f.key))})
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
  async function save() {
    assert.ok(requests.every(r=>r.startsWith('GET ')))
    const sent=page.waitForResponse(r=>creationResponse(r,url),{timeout:8500})
    await tap(321,884)
    const result=await sent
    assert.ok(result.ok())
    const payload=result.request().postDataJSON()
    if (full) assert.equal(payload.name,'Кристалл')
    return payload.data
  }
  await tap(346,94)
  async function bottom() {
    await page.mouse.move(160,520)
    await page.mouse.wheel(0,2000)
    await page.waitForTimeout(1000)
  }
  if (full) {
    await tap(96,187,'Кристалл')
    await capture('magic-main')
    await bottom()
    await capture('magic-sections')
    await page.setViewportSize({width:840,height:1080})
    await capture('magic-tablet',1400)
    await page.setViewportSize({width:1440,height:980})
    await capture('magic-wide',1400)
    assert.ok(requests.every(r=>r.startsWith('GET ')))
    await page.setViewportSize({width:390,height:915})
    await capture('magic-return',1400)
    const result=await save()
    assert.equal(result.attunement,'none')
    return
  }
  if (potion) {
    await tap(97,752,'Настой')
    await tap(315,816)
    await tap(80,309,'2d4+')
    await tap(321,884)
    assert.ok(requests.every(r=>r.startsWith('GET ')))
    await tap(130,311)
    await page.keyboard.press('Control+a')
    await page.keyboard.insertText('2d4+2')
    await tap(90,470,'1d6')
    await capture('potion-new')
    const data=await save()
    assert.deepEqual(data.usable,{healing:'2d4+2',temporary_hp:'1d6'})
    return
  }
  await capture('stock-new')
  await tap(87,387,'Кристалл')
  await tap(316,698)
  await tap(319,699)
  await capture('stock-modes')
  await tap(97,397)
  await capture('stock-initial')
  await tap(321,771)
  await tap(104,708)
  await bottom()
  await tap(347,751)
  await bottom()
  await capture('stock-last')
  const data=await save()
  assert.deepEqual(data.initial_charges,{mode:'roll',formula:'1к8+1'})
  assert.deepEqual(data.dawn_recovery,{mode:'roll',formula:'1к3'})
  assert.deepEqual(data.last_charge,{dice:'d20',failure_max:1,consequence:'lose_magic'})
  assert.equal(data.activation,'equipped')
  assert.equal(data.attunement,'none')
  await page.waitForURL(url+'#/handbook/objects/19?item=117&sourceVersionId=1',{timeout:5500})
  await page.waitForTimeout(1000)
  await tap(325,889)
  await capture('stock-reopened')
  await bottom()
  await tap(321,698)
  await bottom()
  await tap(78,698)
  await tap(125,762,'Искра')
  await bottom()
  await capture('stock-usage')
  await page.mouse.wheel(0,-355)
  await page.waitForTimeout(1000)
  await tap(321,884)
  await tap(92,295,'Попадание')
  await tap(105,724,'2')
  await tap(302,586)
  await capture('stock-activation')
  await tap(92,736)
  await capture('stock-confirmed')
  const sent=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url().split('?')[0]===url+'api/items/117',{timeout:8500})
  await tap(321,884)
  const updated=await sent
  assert.ok(updated.ok())
  const result=updated.request().postDataJSON().data
  assert.deepEqual(result.confirmed_uses,[{title:'Искра',key:'iskra',confirm_label:'Попадание',
    resource_cost:1,cooldown_dawns:2,activation:'carried'}])
  assert.deepEqual(result.last_charge,data.last_charge)
  assert.deepEqual(result.initial_charges,data.initial_charges)
}
