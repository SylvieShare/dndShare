import {createdResource} from './creation-requests.mjs'
import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'

export async function catalogueImagesSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const image=fileURLToPath(new URL('../shared/content/illustrations/brand_mark.webp',import.meta.url))
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const pick=async(x,y)=>{
    const chooser=page.waitForEvent('filechooser',{timeout:4500})
    await tap(x,y)
    await (await chooser).setFiles(image)
    await page.waitForTimeout(900)
  }
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/8')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1900)
  const writes=()=>requests.filter(r=>!r.startsWith('GET '))
  await tap(346,94)
  await tap(114,580)
  await page.keyboard.insertText('Лесной гном')
  await tap(210,486)
  await capture('images-empty')
  await pick(132,738)
  await capture('images-icon')
  await pick(132,815)
  await capture('images-both')
  assert.deepEqual(writes(),[])
  // Drop the first cover request before it reaches the fixture. The icon is already committed.
  let interrupted=false
  const imageVersions=[]
  page.on('request',req=>{
    const location=new URL(req.url())
    if(location.pathname.startsWith('/api/items/117/') && ['POST','DELETE'].includes(req.method()))
      imageVersions.push(location.searchParams.get('expectedVersion'))
  })
  await page.route(u=>u.pathname==='/api/items/117/cover-image',async route=>{
    interrupted=true
    await route.abort('internetdisconnected')
  },{times:1})
  await tap(315,883)
  await capture('images-retry',1300)
  assert.ok(interrupted)
  const create=writes()[0]
  assert.equal(createdResource(create),'items')
  assert.deepEqual(writes(),[create,'POST /items/117/icon-image'])
  await tap(315,883)
  await page.waitForURL(url+'#/handbook/objects/8?item=117&sourceVersionId=1',{timeout:8500})
  await capture('images-created',1200)
  const saved=[create,'POST /items/117/icon-image','POST /items/117/cover-image']
  assert.deepEqual(writes(),saved)
  await tap(326,890)
  await tap(211,295)
  await capture('images-existing')
  await tap(234,814)
  await capture('images-remove')
  await tap(234,814)
  await tap(315,883) // After undo, saving must be disabled.
  assert.deepEqual(writes(),saved)
  await tap(234,814)
  await tap(315,883)
  await capture('images-removed',1400)
  assert.deepEqual(writes(),[...saved,'DELETE /items/117/cover'])
  assert.equal(imageVersions.length,4)
  assert.ok(imageVersions.every(Boolean))
  assert.notEqual(imageVersions[0],imageVersions[1])
  assert.equal(imageVersions[1],imageVersions[2])
  assert.notEqual(imageVersions[2],imageVersions[3])
}
