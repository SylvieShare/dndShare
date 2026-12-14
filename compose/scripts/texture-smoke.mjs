import assert from 'node:assert/strict'

// Both cubes have white material factors. Color can only come from the embedded KTX2 textures.
export async function textureSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/maps/editor/materials')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await capture('texture-plan')
  await page.mouse.click(97,878,{delay:75})
  await capture('texture-3d',2800)
  for(const id of ['24','25'])assert.ok(requests.some(r=>r.endsWith('00000000-0000-0000-0000-0000000000'+id+'/lod')))
  const snapshot=(await page.screenshot()).toString('base64')
  const colored=await page.evaluate(async encoded=>{
    const image=new Image()
    image.src='data:image/png;base64,'+encoded
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const c=canvas.getContext('2d')
    c.drawImage(image,0,0)
    const raw=c.getImageData(0,0,image.width,image.height).data
    const count=[[0,0],[0,0]]
    for(let y=380;y<775;y++)for(let x=45;x<345;x++){
      const index=(y*image.width+x)*4
      const r=raw[index],g=raw[index+1],b=raw[index+2]
      const side=x<195?0:1
      if(r>75&&r>g*1.6&&r>b*1.6)count[side][0]++
      if(b>85&&b>r*1.6&&b>g*1.15)count[side][1]++
    }
    return count
  },snapshot)
  for(const side of colored)assert.ok(side.every(count=>count>160),'Missing color from KTX2 '+JSON.stringify(colored))
}
