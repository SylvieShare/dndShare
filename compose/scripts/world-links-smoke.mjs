import assert from 'node:assert/strict'
import fs from 'node:fs'

export async function worldLinksSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const base=url+'api/sessions/table'
  const port=url+'#/sessions/table?view=locations&location=41'
  await page.setViewportSize({width:1440,height:980})
  await page.goto(port)
  await page.reload()
  const asset=url+'api/storage/images/4101'
  let downloads=0
  await page.route(asset,route=>{
    downloads++
    return route.fulfill({contentType:'image/png',body:fs.readFileSync(new URL('../decals/rune.png',import.meta.url)),
      headers:{'cache-control':'no-store'}})
  })
  await page.waitForSelector('canvas')
  await capture('links-initial',2400)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:55})
    await page.waitForTimeout(500)
  }
  assert.equal(downloads,1)
  await tap(1315,679)
  await capture('links-note')
  await tap(597,498)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('Watch the tide',{delay:35})
  const read=async()=> (await page.request.get(base+'/world')).json()
  const previous=await read()
  const other=previous.quests.find(q=>q.id===61)
  const update=await page.request.patch(base+'/quests/61?expectedVersion='+other.editVersion,{
    data:{...other,relations:[{type:'location',id:41,note:'Second editor'}]},
  })
  assert.ok(update.ok())
  const write=page.waitForResponse(r=>r.request().method()==='PATCH' && r.url().startsWith(base+'/locations/41?'),{timeout:8000})
  await tap(906,582)
  assert.ok((await write).ok())
  const latest=await read()
  const portLinks=latest.locations.find(l=>l.id===41).relations
  assert.equal(portLinks.length,2)
  assert.equal(portLinks.find(l=>l.type==='quest'&&l.id===61).note,'Second editor')
  assert.equal(portLinks.find(l=>l.type==='npc'&&l.id===53).note,'Watch the tide')
  assert.equal(latest.npcs.find(n=>n.id===53).relations.find(l=>l.type==='location'&&l.id===41).note,'Watch the tide')
  await capture('links-merged')
  await tap(836,510)
  await capture('links-picker')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(814,175)
  await capture('links-image-actions',150)
  await tap(846,349) // Все поля
  await capture('links-form')
  await page.mouse.move(731,696)
  await page.mouse.wheel(0,1700)
  await capture('links-form-end')
  await tap(889,401)
  await tap(609,519)
  await capture('links-form-picker')
  await tap(906,824)
  await capture('links-form-draft')
  assert.equal((await read()).locations.find(l=>l.id===41).relations.length,2)
  const save=page.waitForResponse(r=>r.request().method()==='PATCH' && r.url().startsWith(base+'/locations/41?'),{timeout:8000})
  await tap(906,934)
  assert.ok((await save).ok())
  const stored=await read()
  assert.ok(stored.npcs.find(n=>n.id===54).relations.some(l=>l.type==='location' && l.id===41))
  await page.waitForTimeout(600)
  await tap(1250,186)
  await tap(1004,194)
  await page.keyboard.press('Control+a')
  await page.keyboard.type('Draft',{delay:40})
  await page.waitForTimeout(500)
  const player=await (await page.request.get(base)).json()
  player.myRole='player'
  await page.route(base,route=>route.fulfill({json:player}),{times:2})
  await page.route(base+'/locations/41?*',route=>route.fulfill({status:403,json:{}}),{times:1})
  const checked=page.waitForResponse(r=>r.url()===base && r.ok(),{timeout:8000})
  await tap(946,243)
  await checked
  await capture('links-revoked')
  assert.equal((await read()).locations.find(l=>l.id===41).name,'Порт')
  assert.equal(requests.filter(r=>r.startsWith('PATCH /sessions/table/locations/41')).length,2)
  const again=page.waitForResponse(r=>r.url()===base && r.ok(),{timeout:6500})
  const count=requests.filter(r=>r==='GET /sessions/table/world').length
  await tap(154,75)
  await again
  await capture('links-player')
  assert.equal(requests.filter(r=>r==='GET /sessions/table/world').length,count)
  assert.equal(downloads,1,'Private image was downloaded again while access was closed')
  // Re-enter the GM workspace in the same process, without a browser reload.
  await page.goto(url+'#/sessions')
  await page.waitForTimeout(800)
  const fresh=page.waitForResponse(r=>r.url()===asset && r.ok(),{timeout:8000})
  await page.goto(port)
  await fresh
  await capture('links-reopened-owner')
  assert.equal(downloads,2,'A later grant reused the old private image pool')
}
