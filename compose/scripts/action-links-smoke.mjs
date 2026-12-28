import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

export async function actionLinksSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const schema=JSON.parse(readFileSync(new URL('../../resources/items/item_3_shema.json',import.meta.url),'utf8'))
  const binding=process.argv.includes('--effect-bindings')
  const actions=schema.find(field=>field.key===(binding?'status_effects':'feature_actions'))
  const fields=['key','title','action_type','uses_resource','resource_key','resource_cost','resource_item_id',
    'resource_pool_key','target_kind','status_effect_code','required_status_codes']
  actions.fields=actions.fields.filter(f=>(binding?['key','effect','parameter_bindings']:fields).includes(f.key))
  if (binding) {
    await page.route(/\/api\/(handbook\/sync|items(?:\/by-ids)?)(?:\?|$)/,async route=>{
      if (route.request().method()!=='GET') return route.continue()
      const response=await route.fetch()
      const json=await response.json()
      const items=json.items ?? json.entries?.map(r=>r.item) ?? []
      for (const item of items) if (item.id===190) item.data.rules=[{kind:'armor_bonus',value_parameter:'ac'}]
      await route.fulfill({response,json})
    })
  }
  await page.route(url+'api/item-types**',async route=>{
    const response=await route.fetch()
    const json=await response.json()
    json.types.find(t=>t.id===3).fields=[actions]
    await route.fulfill({response,json})
  })
  await page.route(url+'api/items/rule-references**',async route=>{
    const query=new URL(route.request().url()).searchParams
    const kind=query.get('kind')
    const references=kind==='resource'
      ? [{itemId:81,itemName:'Путь стихий',key:'ki',title:'Энергия',block:'Отдельный ресурс',kind}]
      : [{itemId:82,itemName:'Метка',key:'mark',title:'Метка',block:'Эффект',kind}]
    await route.fulfill({json:{references}})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/3')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2100)
  async function tap(x,y,text) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(520)
    if (text) {
      await page.keyboard.insertText(text)
      await page.waitForTimeout(440)
    }
  }
  await tap(346,94)
  await tap(97,752,'Стихии')
  await tap(315,816)
  await tap(79,813)
  if (binding) {
    await tap(321,673)
    await tap(321,673)
    await tap(85,775)
    await capture('binding-new')
    await tap(321,700)
    await capture('binding-options')
    await tap(123,639)
    await tap(128,706)
    await page.keyboard.press('Control+a')
    await page.keyboard.insertText('3')
    await capture('binding-fixed')
    const sent=page.waitForResponse(r=>creationResponse(r,url),{timeout:8500})
    await tap(315,885)
    const result=await sent
    assert.ok(result.ok())
    const link=result.request().postDataJSON().data.status_effects[0]
    assert.deepEqual(link,{effect:{id:190},key:'pokrov',parameter_bindings:[{key:'ac',source:'fixed',value:3}]})
    return
  }
  await capture('links-new')
  await tap(104,381,'Удар')
  await tap(319,646)
  await capture('links-modes')
  await tap(145,534)
  await tap(321,660)
  await capture('links-picker')
  await tap(87,810)
  await tap(313,547)
  await tap(87,810)
  await capture('links-chosen')
  async function save(method,path) {
    const sent=page.waitForResponse(r=>path==='items'?creationResponse(r,url):r.request().method()===method && r.url().split('?')[0]===url+'api/'+path,{timeout:8500})
    await tap(315,885)
    const result=await sent
    assert.ok(result.ok())
    return result.request().postDataJSON().data.feature_actions[0]
  }
  assert.ok(requests.every(r=>r.startsWith('GET ')))
  const action=await save('PUT','items')
  assert.deepEqual(action,{key:'udar',title:'Удар',action_type:'action',required_status_codes:['mark'],
    uses_resource:true,resource_item_id:81,resource_key:'ki',resource_cost:1})
  await page.waitForURL(url+'#/handbook/objects/3?item=117&sourceVersionId=1',{timeout:5500})
  await page.waitForTimeout(1000)
  await tap(316,885)
  await tap(321,642)
  await capture('links-reopened',1200)
  await tap(321,731)
  await tap(89,525)
  const updated=await save('PUT','items/117')
  assert.deepEqual(updated,{key:'udar',title:'Удар',action_type:'action',required_status_codes:['mark'],uses_resource:false})
}
