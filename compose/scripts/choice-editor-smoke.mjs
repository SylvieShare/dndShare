import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

export async function choiceEditorSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const schema=JSON.parse(readFileSync(new URL('../../resources/items/item_7_shema.json',import.meta.url),'utf8'))
  const filters=process.argv.includes('--filter-profile')
  const group=process.argv.includes('--grant-profile')?'granted_spells':
    process.argv.includes('--requirement-profile')?'prereq':'choices'
  await page.route(url+'api/suggest/16',route=>route.fulfill({json:{items:[
    {id:4,typeId:16,value:'Интеллект'},{id:5,typeId:16,value:'Мудрость'}
  ]}}))
  await page.route(url+'api/item-types**',async route=>{
    const response=await route.fetch()
    const json=await response.json()
    if (filters) {
      const spell=JSON.parse(readFileSync(new URL('../../resources/items/item_5_shema.json',import.meta.url),'utf8'))
      json.types.find(t=>t.id===5).fields=spell.filter(f=>['lvl','classes'].includes(f.key))
    }
    json.types.find(t=>t.id===7).fields=schema.filter(f=>f.key===group)
    await route.fulfill({response,json})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/7')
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
  async function bottom() {
    await page.mouse.move(160,520)
    await page.mouse.wheel(0,2000)
    await page.waitForTimeout(1000)
  }
  if (group==='granted_spells') {
    await tap(321,883)
    assert.ok(requests.every(r=>r.startsWith('GET ')))
    await tap(325,425)
    await capture('grant-options')
    await tap(90,569)
    await tap(316,576)
    await capture('grant-ability')
    await tap(89,672)
    await tap(340,700)
    await capture('grant-selected')
    const data=await save()
    assert.deepEqual(data.granted_spells,[{spell:53,level:1,ability:4,slotless:true}])
    return
  }
  if (group==='prereq') {
    await page.keyboard.insertText('4')
    await page.waitForTimeout(500)
    await tap(345,632)
    await capture('editor-prereq')
    assert.deepEqual((await save()).prereq,{min_level:4,spellcasting:true})
    return
  }
  await tap(97,369,filters?'Класс':'Школа')
  await tap(318,675)
  await tap(88,728)
  await bottom()
  await tap(108,280,filters?'Бард':'Некромантия')
  if (filters) {
    await tap(120,414)
    await page.keyboard.press('Control+a')
    await page.keyboard.insertText('51')
    await page.waitForTimeout(500)
  }
  await capture('editor-options')
  const created=await save()
  assert.equal(created.choices[0].key,filters?'klass':'shkola')
  assert.equal(created.choices[0].options[0].value,filters?'51':'nekromantiya')
  await page.waitForURL(url+'#/handbook/objects/7?item=117&sourceVersionId=1',{timeout:5500})
  await page.waitForTimeout(1000)
  await tap(325,889)
  await tap(76,698)
  await tap(106,498,'Заклинание')
  await tap(310,694)
  await tap(97,579)
  await tap(320,745)
  await capture('editor-collections')
  await tap(112,602)
  await bottom()
  if (filters) {
    await capture('filter-start')
    await tap(348,471)
    await tap(315,528)
    await tap(98,626)
    await tap(315,585)
    await tap(118,730)
    await tap(321,361)
    await tap(98,457)
    await capture('filter-conditions')
    await tap(96,430,'1')
    await capture('filter-populated')
    const sent=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url().split('?')[0]===url+'api/items/117',{timeout:8500})
    await tap(320,884)
    const result=await sent
    assert.ok(result.ok())
    const choice=result.request().postDataJSON().data.choices[1]
    assert.deepEqual(choice.item_filter_from_choice,{path:'classes.id',choice_key:'klass'})
    assert.deepEqual(choice.item_filter,{lvl:1})
    return
  }
  await tap(321,418)
  await tap(103,510)
  await tap(347,584)
  await bottom()
  await capture('editor-spell-choice')
  const sent=page.waitForResponse(r=>r.request().method()==='PUT'&&r.url().split('?')[0]===url+'api/items/117',{timeout:8500})
  await tap(320,884)
  const result=await sent
  assert.ok(result.ok())
  const choices=result.request().postDataJSON().data.choices
  assert.deepEqual(choices[0],created.choices[0])
  assert.deepEqual(choices[1],{key:'zaklinanie',text:'Заклинание',source:'item',count:1,
    from_item_type_id:5,depends_on_choice:'shkola',grant_spells:true})
}
