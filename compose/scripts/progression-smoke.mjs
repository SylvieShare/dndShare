import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

export async function progressionSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const schema=JSON.parse(readFileSync(new URL('../../resources/items/item_3_shema.json',import.meta.url),'utf8'))
  const derived=process.argv.includes('--derived-profile')
  const keys=derived?['derived_effects']:['scaling','display_scaling']
  await page.route(url+'api/item-types**',async route=>{
    const response=await route.fetch()
    const json=await response.json()
    json.types.find(t=>t.id===3).fields=schema.filter(f=>keys.includes(f.key))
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
  if (derived) {
    await tap(79,813)
    await tap(321,676)
    await capture('derived-new')
    await tap(87,275)
    await tap(102,499,'2')
    await tap(345,581)
    await tap(345,638)
    await capture('derived-armor')
    const result=await save()
    assert.deepEqual(result.derived_effects,[{kind:'armor_bonus',level:1,value:2,requires_no_armor:true,allow_shield:true}])
    return
  }
  await tap(346,689)
  await tap(103,744)
  await tap(145,621,'+2')
  await tap(256,629,'3')
  await capture('progression-new')
  await tap(320,814)
  await tap(74,813)
  await tap(187,754,'Бонус +2')
  await tap(340,387)
  await capture('progression-confirm')
  await tap(212,505)
  const data=await save()
  assert.deepEqual(data,{scaling:[{level:1,value:'+2',uses:3}],display_scaling:[{level:1,label:'Бонус +2'}]})
  await page.waitForURL(url+'#/handbook/objects/3?item=117&sourceVersionId=1',{timeout:5500})
  await page.waitForTimeout(1000)
  await tap(325,889)
  await capture('progression-reopened')
  await tap(340,376)
  await tap(288,505)
  const sent=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url().split('?')[0]===url+'api/items/117',{timeout:8500})
  await tap(321,884)
  const result=await sent
  assert.ok(result.ok())
  assert.deepEqual(result.request().postDataJSON().data,{...data,scaling:[{level:1,value:'+2'}]})
}
