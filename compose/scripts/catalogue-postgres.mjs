import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap}=await sessionFixture(origin,hero,'catalogue')
try {
  const page=await login('owner'),manager=await login('guest'),reader=await login('peer')
  const bucket=process.env.DND_FIXTURE_BUCKET
  assert.match(bucket,/^http:\/\/127\.0\.0\.1:\d+\/test$/)
  const publicBase='https://storage.yandexcloud.net/dndshare'
  const images=[]
  await page.route(publicBase+'/**',async route=>{
    const url=route.request().url()
    const response=await page.request.get(bucket+url.slice(publicBase.length))
    images.push([url,response.status()])
    await route.fulfill({response,headers:{'content-type':'image/png','access-control-allow-origin':origin}})
  })
  const item=origin+'/api/items/117'
  const read=async()=> (await json(await page.request.get(origin+'/api/items/by-ids?ids=117'))).items[0]
  const initial=await read()
  const change=(client,row,name)=>client.request.put(item,{params:{expectedVersion:row.changedAt},data:{name,data:row.data}})
  assert.equal((await change(reader,initial,'Чужая правка')).status(),401)
  await page.goto(origin+'/handbook/objects/8?item=117&sourceVersionId=1')
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2500)
  await shot(page,'open')
  await tap(page,326,890)
  await shot(page,'edit')
  await tap(page,92,393)
  await page.keyboard.press('Control+a')
  await page.keyboard.insertText('Лесной гном')
  await page.waitForTimeout(450)
  await tap(page,211,295)
  await shot(page,'images')
  // Playwright Firefox fires cancel before setFiles on intercepted file pickers,
  // even on a bare HTML input. Ignore only that event for this scripted choice.
  if(browser.browserType().name()==='firefox')await page.evaluate(()=>{
    const inputClick=HTMLInputElement.prototype.click
    HTMLInputElement.prototype.click=function(){
      if(this.type==='file' && this.accept==='image/*'){
        HTMLInputElement.prototype.click=inputClick
        this.addEventListener('cancel',e=>e.stopImmediatePropagation(),{capture:true,once:true})
      }
      return inputClick.call(this)
    }
  })
  const chooser=page.waitForEvent('filechooser',{timeout:4500})
  await page.mouse.click(127,815,{delay:50})
  const file=await chooser
  await file.setFiles({name:'cover.webp',mimeType:'image/webp',
    buffer:readFileSync(new URL('../shared/content/illustrations/brand_mark.webp',import.meta.url))})
  await page.waitForTimeout(850)
  await shot(page,'selected')
  const cover=item+'/cover-image'
  const first=page.waitForResponse(r=>r.url().startsWith(cover),{timeout:8000})
  let saved,updated,managerStatus
  await page.route(url=>url.pathname==='/api/items/117/cover-image',async route=>{
    try {
      saved=await read()
      managerStatus=(await change(manager,saved,'Гном леса')).status()
      updated=await read()
    } finally {await route.continue()}
  },{times:1})
  await tap(page,315,883)
  const refused=await first
  assert.equal(saved.name,'Лесной гном')
  assert.equal(managerStatus,204)
  assert.equal(updated.name,'Гном леса')
  assert.equal(refused.status(),409)
  assert.equal(new URL(refused.url()).searchParams.get('expectedVersion'),saved.changedAt)
  // Compose renders the button on canvas. The rejected POST is followed
  // by a fresh GET, during which the retry action is still disabled.
  const deadline=Date.now()+8000
  while(true){
    const sample=await page.screenshot({clip:{x:302,y:867,width:40,height:29}})
    const ready=await page.evaluate(async data=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,40,29).data
      let active=0
      for(let i=0;i<pixels.length;i+=4)if(pixels[i+2]>180 && pixels[i+2]-pixels[i+1]>70)active++
      return active>450
    },sample.toString('base64'))
    if(ready)break
    assert.ok(Date.now()<deadline,'retry did not become available')
    await page.waitForTimeout(100)
  }
  await shot(page,'conflict')
  const retry=page.waitForResponse(r=>r.url().startsWith(cover),{timeout:8000})
  await tap(page,315,883)
  const accepted=await retry
  assert.ok(accepted.ok())
  assert.equal(new URL(accepted.url()).searchParams.get('expectedVersion'),updated.changedAt)
  await page.waitForTimeout(1100)
  await shot(page,'result')
  const result=await read()
  assert.equal(result.name,updated.name)
  assert.ok(result.coverImageUrl)
  assert.equal((await accepted.json()).coverImageUrl,result.coverImageUrl)
  await tap(page,326,890)
  await tap(page,211,295)
  await page.waitForTimeout(700)
  await shot(page,'reopened')
  assert.ok(images.some(([url,status])=>url===result.coverImageUrl && status===200))
  // Replace the cover after the editor's last GET, just before its DELETE reaches the API.
  const oldObject=bucket+result.coverImageUrl.slice(publicBase.length)
  const png=await page.request.get(oldObject)
  assert.equal(png.status(),200)
  await tap(page,232,812)
  await shot(page,'pending-removal')
  let replacement
  const deletion=page.waitForResponse(r=>r.request().method()==='DELETE'&&r.url().startsWith(item+'/cover?'),{timeout:8000})
  await page.route(url=>url.pathname==='/api/items/117/cover',async route=>{
    try {
      replacement=await manager.request.post(cover,{params:{expectedVersion:result.changedAt},
        multipart:{file:{name:'next.png',mimeType:'image/png',buffer:await png.body()}}})
    } finally {await route.continue()}
  },{times:1})
  await tap(page,315,883)
  const stale=await deletion
  const newest=await json(replacement)
  assert.equal(stale.status(),409)
  assert.equal(new URL(stale.url()).searchParams.get('expectedVersion'),result.changedAt)
  assert.notEqual(newest.coverImageUrl,result.coverImageUrl)
  await shot(page,'stale-removal')
  await page.waitForTimeout(600)
  await shot(page,'review')
  await tap(page,197,529) // Back keeps the pending change in the editor.
  await shot(page,'retained')
  assert.ok(!images.some(([url])=>url===newest.coverImageUrl))
  await tap(page,315,883)
  const refresh=page.waitForResponse(r=>r.url()===newest.coverImageUrl && r.ok(),{timeout:12000})
  await tap(page,285,529)
  await refresh
  await page.waitForTimeout(700)
  await shot(page,'refreshed')
  assert.equal((await read()).coverImageUrl,newest.coverImageUrl)
  assert.equal((await page.request.get(oldObject)).status(),404)
  assert.equal((await page.request.get(bucket+newest.coverImageUrl.slice(publicBase.length))).status(),200)
  assert.deepEqual(requests.filter(r=>/ (PUT|POST|DELETE) .*items/.test(r)),[
    'owner 204 PUT /api/items/117','owner 409 POST /api/items/117/cover-image','owner 200 POST /api/items/117/cover-image',
    'owner 409 DELETE /api/items/117/cover'])
  assert.deepEqual(errors,['owner 409 /api/items/117/cover-image','owner 409 /api/items/117/cover'])
} finally {
  console.log(requests.slice(-12),errors)
  await browser.close()
}
