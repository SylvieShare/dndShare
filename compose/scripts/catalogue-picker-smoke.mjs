import {creationResponse,createdResource} from './creation-requests.mjs'
import assert from 'node:assert/strict'

export function pickerFixture({types,items,glossary}) {
  types.find(t=>t.id===8).fields=[
    {key:'talent',name:'Связанная запись',type:'item',item_type_id:5,reference_shape:'object'},
    {key:'languages',name:'Языки',type:'suggest_array',suggestTypeId:1},
    {key:'related',name:'Дополнительно',type:'item_array',item_type:5},
  ]
  types.find(t=>t.id===5).fields=[
    {key:'lvl',name:'Круг',type:'int',filter:true,group:true,filter_values:[0,1,2]},
  ]
  glossary.push({id:28,typeId:1,value:'Лесной',code:'sylvan',desc:'Эльфийское наречие.'})
  const base=items.find(r=>r.id===53)
  for(const [i,name] of ['Аврора','Буря'].entries()){
    items.push({...base,id:13800+i,name,nameEn:i?'Tempest':'Aurora',data:{lvl:i+1,desc:'Проверка выбора записи.'}})
  }
}

export async function cataloguePickerSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const path=url+'#/handbook/objects/8'
  await page.goto(path)
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1900)
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(520)}
  await tap(346,94)
  await capture('edit-pick-start')
  await tap(69,638)
  await page.keyboard.type('Test entry',{delay:50})
  // A downloaded library must be sufficient for the entire form until submission.
  assert.ok(requests.includes('GET /handbook/sync'))
  await page.context().setOffline(true)
  await tap(267,701)
  await capture('edit-pick-list')
  await tap(103,98)
  await page.keyboard.type('Aurora',{delay:50})
  await capture('edit-pick-query',1000)
  const queryClip={x:22,y:240,width:338,height:320}
  const filtered=await page.screenshot({clip:queryClip})
  await tap(149,157)
  await capture('edit-pick-preview')
  await page.setViewportSize({width:980,height:800})
  await capture('edit-pick-tablet',1200)
  await page.setViewportSize({width:1440,height:940})
  await capture('edit-pick-wide',1050)
  await page.setViewportSize({width:390,height:915})
  await capture('edit-pick-compact',1100)
  await tap(40,44)
  await page.waitForTimeout(600)
  assert.ok(filtered.equals(await page.screenshot({clip:queryClip})),'Field search reset after resizing')
  await tap(149,157)
  await tap(323,881)
  await capture('edit-pick-chosen')
  await tap(293,759)
  await capture('edit-pick-words')
  assert.equal(page.url(),path)
  await tap(95,438)
  await page.keyboard.type('sylvan',{delay:45})
  await capture('edit-pick-code')
  await tap(140,543)
  await capture('edit-pick-word-selected')
  await tap(143,815)
  await capture('edit-pick-many')
  await tap(126,302)
  await capture('edit-pick-second')
  await tap(320,883)
  await capture('edit-pick-final')
  assert.equal(page.url(),path)
  assert.equal(requests.filter(r=>createdResource(r)==='items').length,0)
  await page.context().setOffline(false)
  const saving=page.waitForResponse(r=>creationResponse(r,url),{timeout:8500})
  await tap(313,883)
  const response=await saving
  assert.ok(response.ok())
  const body=response.request().postDataJSON()
  assert.equal(body.name,'Test entry')
  assert.deepEqual(body.data.talent,{id:13800})
  assert.deepEqual(body.data.languages,[28])
  assert.deepEqual(body.data.related,[{id:13801}])
  assert.equal(requests.filter(r=>createdResource(r)==='items').length,1)
  await capture('edit-pick-saved')
  console.log('Typed item, multi-select and dictionary code survived one save')
  await page.goto(url+'#/char/hero?tab=spells')
  await page.waitForTimeout(2100)
  await page.mouse.move(165,657)
  await page.mouse.wheel(0,4200)
  await page.waitForTimeout(1000)
  await tap(156,875)
  await capture('edit-pick-spells')
  await tap(246,99)
  await capture('edit-pick-circle')
  await tap(148,213)
  await capture('edit-pick-spell')
  const endpoint=url+'api/char/hero/data'
  assert.ok(!requests.includes('PATCH /char/hero/data'))
  const saveSpell=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint,{timeout:8500})
  await tap(322,882)
  const updated=await saveSpell
  assert.ok(updated.ok())
  const hero=await (await page.request.get(url+'api/char/hero')).json()
  assert.deepEqual(hero.data.values.spells.tabs[0].spells.map(it=>it.id),[53,96,13801])
  assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,1)
  assert.ok(page.url().endsWith('#/char/hero?tab=spells'))
  console.log('Spell picker saved only the selected spell and preserved the spell tab')
}
