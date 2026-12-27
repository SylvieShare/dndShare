import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'

const image=fileURLToPath(new URL('../shared/content/illustrations/brand_mark.webp',import.meta.url))
export async function decalsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/maps/editor/library')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:75})
    await page.waitForTimeout(480)
  }
  async function save() {
    const done=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===url+'api/maps/library',{timeout:8500})
    await tap(253,32)
    const result=await done
    assert.ok(result.ok())
    return result.request().postDataJSON().patches
  }
  const writes=()=>requests.filter(s=>s==='PATCH /maps/library').length
  const first=writes()
  await page.waitForTimeout(1100)
  await tap(300,876)
  await tap(300,876)
  await tap(38,239)
  await capture('decal-palette')
  await tap(124,545)
  await tap(52,740)
  assert.equal(writes(),first)
  await tap(233,416)
  await capture('decal-rune',1200)
  const beforeHover=(await page.screenshot()).toString('base64')
  await page.mouse.move(227,417)
  await capture('decal-hover',370)
  const border=await page.evaluate(async images=>{
    const [before,after]=await Promise.all(images.map(async encoded=>{
      const image=new Image()
      image.src='data:image/png;base64,'+encoded
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      return ctx.getImageData(201,391,64,69).data
    }))
    // Check the green 55% overlay against the actual lit colour under it,
    // independently of the albedo or the sun colour.
    const tint=[99,214,149]
    let edge=0
    for(let i=0;i<before.length;i+=4) {
      if(after[i+1]-before[i+1]>24 && tint.every((v,c)=>
        Math.abs(after[i+c]-(.55*v+.45*before[i+c]))<6))edge++
    }
    return edge
  },[beforeHover,(await page.screenshot()).toString('base64')])
  assert.ok(border>20,'Missing hover outline around the rune: '+border)
  await page.mouse.down()
  await page.waitForTimeout(770)
  await capture('decal-moving',180)
  await page.mouse.move(285,755,{steps:10})
  await page.keyboard.press('Escape')
  await page.waitForTimeout(300)
  await page.mouse.up()
  await page.waitForTimeout(700)
  await tap(227,417)
  await capture('decal-settings')
  await tap(250,355)
  await tap(276,844)
  assert.equal(writes(),first)
  const patches=await save()
  assert.equal(patches.length,2)
  assert.deepEqual(patches[0].path,['document','decals'])
  const decal=patches[0].value[0]
  assert.equal(decal.imageUrl,'/images/maps/decals/rune.svg')
  assert.deepEqual(decal.anchor,{kind:'object',id:'study'})
  assert.ok(Math.abs(Math.hypot(...decal.normal)-1)<.01)
  assert.equal(patches[1].value.id,decal.id)
  assert.notEqual(patches[1].value.rotation,0)
  await page.waitForTimeout(750)
  await tap(38,239)
  await tap(126,157)
  await tap(125,391)
  await page.keyboard.type('Seal',{delay:40})
  const chooser=page.waitForEvent('filechooser',{timeout:6500})
  await tap(150,453)
  await (await chooser).setFiles(image)
  await capture('decal-upload',1050)
  const uploaded=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===url+'api/maps/decals',{timeout:8500})
  await tap(274,653)
  const response=await uploaded
  assert.ok(response.ok())
  const asset=await response.json()
  assert.equal(asset.category,'custom')
  assert.equal(asset.name,'Seal')
  await capture('decal-personal')
  assert.ok(requests.includes('GET '+asset.imageUrl.slice(4)))
  assert.equal(writes(),first+1,'uploading must not place another decal')
  await page.reload()
  await page.waitForSelector('canvas')
}
