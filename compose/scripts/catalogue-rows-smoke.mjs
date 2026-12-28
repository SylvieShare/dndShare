import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

// Isolate the actual class resource section, including its defaults and nested progression.
export async function catalogueRowsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const schema=JSON.parse(readFileSync(new URL('../../resources/items/item_9_shema.json',import.meta.url),'utf8'))
  const armor=JSON.parse(readFileSync(new URL('../../resources/items/item_12_shema.json',import.meta.url),'utf8'))
  const resources=schema.find(field=>field.key==='class_resources')
  assert.ok(resources)
  await page.route(url+'api/item-types**',async route=>{
    const response=await route.fetch()
    const json=await response.json()
    json.types.find(t=>t.id===9).fields=[resources]
    json.types.push({id:12,name:'Доспехи',countItems:0,fields:armor.filter(f=>['category','armor'].includes(f.key))})
    await route.fulfill({response,json})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/9')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1900)
  async function tap(x,y,text) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(480)
    if (text) {
      await page.keyboard.insertText(text)
      await page.waitForTimeout(420)
    }
  }
  async function submit(method,path) {
    const sent=page.waitForResponse(r=>path==='items'?creationResponse(r,url):r.request().method()===method && r.url().split('?')[0]===url+'api/'+path,{timeout:8500})
    await tap(321,884)
    const result=await sent
    assert.ok(result.ok())
    return result.request().postDataJSON().data
  }
  if (process.argv.includes('--armor-profile')) {
    await page.goto(url+'#/handbook/objects/12')
    await page.waitForTimeout(1400)
    await tap(346,94)
    await tap(96,697,'Щит')
    await tap(310,755)
    await capture('armor-options')
    await tap(74,695)
    await capture('armor-profile')
    const data=await submit('PUT','items')
    assert.deepEqual(data,{category:'shield',armor:{shield:true,shield_bonus:2}})
    return
  }
  await tap(346,94)
  await tap(97,752,'Страж')
  await tap(315,816)
  await tap(79,813)
  await capture('rows-blank')
  await tap(95,369,'Ярость')
  await tap(80,573,'2')
  await tap(315,632)
  await tap(79,690)
  await capture('rows-invalid')
  await tap(320,883)
  assert.ok(requests.every(r=>r.startsWith('GET ')))
  await tap(97,752,'3')
  await tap(72,820,'4')
  await capture('rows-progression')
  await tap(321,302)
  await tap(63,814)
  await tap(85,424,'Ярость')
  await capture('rows-keys')
  const rows=(await submit('PUT','items')).class_resources
  assert.deepEqual(rows,[
    {title:'Ярость',key:'yarost',level:1,max_use:2,scaling:[{level:3,uses:4}]},
    {title:'Ярость',key:'yarost_2',level:1},
  ])
  await page.waitForURL(url+'#/handbook/objects/9?item=117&sourceVersionId=1',{timeout:5500})
  await page.waitForTimeout(1000)
  await tap(326,888)
  await tap(320,582)
  await capture('rows-reopened')
  await tap(175,443,' героя')
  await page.mouse.move(158,565)
  await page.mouse.wheel(0,2000)
  await capture('rows-actions',1200)
  await tap(120,582)
  await capture('rows-reordered')
  // The maximum remains editable without reopening the moved row.
  await tap(96,237)
  await page.keyboard.press('Control+a')
  await page.keyboard.insertText('5')
  await page.waitForTimeout(500)
  const updated=(await submit('PUT','items/117')).class_resources
  assert.deepEqual(updated,[rows[1],{...rows[0],title:'Ярость героя',max_use:5}])
}
