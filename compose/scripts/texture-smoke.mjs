import assert from 'node:assert/strict'

// Both cubes have white material factors. Color can only come from the embedded KTX2 textures.
export async function textureSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/maps/editor/materials')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await capture('texture-open')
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
    for(let y=325;y<715;y++)for(let x=100;x<370;x++){
      const index=(y*image.width+x)*4
      const r=raw[index],g=raw[index+1],b=raw[index+2]
      const side=x<233?0:1
      if(r>75&&r>g*1.6&&r>b*1.6)count[side][0]++
      if(b>85&&b>r*1.6&&b>g*1.15)count[side][1]++
    }
    const sample=(x,y)=>Array.from(c.getImageData(x,y,1,1).data).slice(0,3)
    return {count,faces:[[178,433],[211,443],[154,481],[183,488],[282,538],[310,522]]
      .map(([x,y])=>sample(x,y))}
  },snapshot)
  // Inside each face, away from antialiased edges and controls. Reference
  // colours were sampled on the pinned Vue distribution with this viewport.
  const vue=[[228,101,62],[88,171,212],[0,87,149],[136,22,13],[0,83,147],[133,20,11]]
  let worst=0
  for(const [i,pixel] of colored.faces.entries())
    for(const [c,value] of pixel.entries())worst=Math.max(worst,Math.abs(value-vue[i][c]))
  console.log('Texture samples, maximum channel difference vs Vue',worst,JSON.stringify(colored.faces))
  assert.ok(worst<=10,'Unexpected colour on a textured face')
  for(const side of colored.count)assert.ok(side.every(count=>count>160),'Missing color from KTX2 '+JSON.stringify(colored))
}
