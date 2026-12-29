import assert from 'node:assert/strict'
import fs from 'node:fs'

export function configureRedWeapon(data){
  const values=data.runner.data.values
  values.skills.push({uid:'auto',key:'autofire',rank:6})
  values.inventory.entries=[
    {uid:'gun',key:'weapon-assault-rifle',count:1,equipped:true,loaded:4,ammoUid:'basic'},
    {uid:'basic',key:'ammo-rifle-basic',count:6},
    {uid:'ap',key:'ammo-rifle-armor-piercing',count:30},
  ]
  const core=JSON.parse(fs.readFileSync(new URL('../../internal/cyberpunkred/core.json',import.meta.url)))
  data.extraRedItems=values.inventory.entries.map(({key},i)=>{
    const row=core.items.find(x=>x.key===key)
    return {id:1000+i,typeId:20,name:row.name,data:{red_key:key,red_kind:row.kind,facts:row.facts}}
  })
}

export async function redWeaponSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const actor=url+'api/char/runner'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  await page.goto(url+'#/char/runner?tab=inventory')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('red-weapon',2200)
  await tap(225,546)
  await capture('red-weapon-reload')
  await tap(150,503)
  await capture('red-weapon-loaded')
  await tap(60,545)
  await capture('red-weapon-attack')
  await tap(250,294)
  await capture('red-weapon-modes')
  await tap(120,500)
  await capture('red-weapon-mode-selected')
  const rows=async()=> (await (await page.request.get(actor)).json()).data.values.inventory.entries
  const [gun,stock,ap]=await rows()
  assert.equal(gun.loaded,25)
  assert.equal(gun.ammoUid,'ap')
  assert.equal(stock.count,10)
  assert.equal(ap.count,5)
  const packets=[]
  await page.route(actor+'/red-roll',route=>{
    packets.push(route.request().postDataJSON())
    return route.abort()
  })
  await tap(93,397)
  await page.keyboard.type('1')
  await capture('red-weapon-defense')
  await tap(278,616)
  await capture('red-weapon-offline')
  assert.equal(packets.length,1)
  assert.equal(packets[0].kind,'attack')
  assert.equal(packets[0].mode,'autofire')
  assert.equal(packets[0].entryUid,'gun')
  assert.equal(packets[0].dv,1)
  assert.equal(packets[0].distance,undefined)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('red-weapon-pending',2200)
  assert.equal(packets.length,1)
  assert.deepEqual(await rows(),[gun,stock,ap])
  assert.equal(requests.filter(r=>r==='PATCH /char/runner/data').length,1)
}
