import fs from 'node:fs'
import assert from 'node:assert/strict'
import {createHash} from 'node:crypto'

// Two copies of the same mesh. The colour is constant for every face. Only
// normalTexture.scale differs. Generate the 16x16 tangent-space test data here.
function normalCube(png,scale) {
  const box=fs.readFileSync(new URL('../../frontend/tests/maps/fixtures/data/box-pbr-uastc.glb',import.meta.url))
  const end=20+box.readUInt32LE(12)
  const doc=JSON.parse(box.toString('utf8',20,end))
  const payload=box.subarray(end+8)
  const view=doc.bufferViews.length
  doc.bufferViews.push({buffer:0,byteOffset:payload.length,byteLength:png.length})
  doc.buffers[0].byteLength=payload.length+png.length
  doc.images=[{bufferView:view,mimeType:'image/png'}]
  doc.textures=[{source:0}]
  doc.extensionsRequired=(doc.extensionsRequired??[]).filter(name=>name!=='KHR_texture_basisu')
  doc.extensionsUsed=(doc.extensionsUsed??[]).filter(name=>name!=='KHR_texture_basisu')
  doc.materials=[{pbrMetallicRoughness:{baseColorFactor:[.4,.4,.4,1],metallicFactor:0,roughnessFactor:1},
    normalTexture:{index:0,scale}}]
  const text=Buffer.from(JSON.stringify(doc))
  function chunk(type,bytes,padding=0) {
    const n=(bytes.length+3)&~3
    const chunk=Buffer.alloc(8+n,padding)
    chunk.writeUInt32LE(n)
    chunk.writeUInt32LE(type,4)
    bytes.copy(chunk,8)
    return chunk
  }
  const bytes=Buffer.concat([box.subarray(0,12),chunk(0x4e4f534a,text,32),
    chunk(0x004e4942,Buffer.concat([payload,png]))])
  bytes.writeUInt32LE(bytes.length,8)
  return bytes
}

export async function normalScene(page,url) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const png=Buffer.from(await page.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=canvas.height=16
    const ctx=canvas.getContext('2d')
    for(let i=0;i<256;i++){
      const x=i%16,y=Math.floor(i/16)
      ctx.fillStyle=(x+y)%2===0?'#ff8080':'#008080'
      ctx.fillRect(x,y,1,1)
    }
    return canvas.toDataURL('image/png').split(',')[1]
  }),'base64')
  const board=await (await page.request.get(url+'api/maps/materials')).json()
  const catalogue=await (await page.request.get(url+'api/maps/models')).json()
  board.id='relief'
  board.name='Рельеф'
  const routes=[]
  async function mock(path,response){
    const handler=r=>r.fulfill(response)
    await page.route(path,handler)
    routes.push([path,handler])
  }
  const seen=new Set()
  for (const [i,row] of board.document.objects.entries()) {
    const model=catalogue.find(m=>m.uuid===row.modelId)
    const bytes=normalCube(png,i)
    const hash=createHash('sha256').update(bytes).digest('hex')
    const uuid='00000000-0000-0000-0000-00000000003'+i
    row.modelId=uuid
    const lodUrl='/api/maps/models/'+uuid+'/lod?sha='+hash
    catalogue.push({...model,id:'relief'+i,uuid,name:'Рельеф '+i,lodUrl,assetBytes:{lod:bytes.length}})
    const path=url.slice(0,-1)+lodUrl
    const serve=async r=>{
      seen.add(i)
      await r.fulfill({contentType:'model/gltf-binary',body:bytes})
    }
    await page.route(path,serve)
    routes.push([path,serve])
  }
  await mock(url+'api/maps/relief',{json:board})
  await mock(url+'api/maps/models',{json:catalogue})
  return {seen,modelId:board.document.objects[1].modelId,close:async()=>{for(const [path,handler] of routes)await page.unroute(path,handler)}}
}

export async function reliefPixels(page) {
  const shot=await page.screenshot()
  return page.evaluate(async encoded=>{
    const image=new Image()
    image.src='data:image/png;base64,'+encoded
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const ctx=canvas.getContext('2d')
    ctx.drawImage(image,0,0)
    const w=canvas.width
    const data=ctx.getImageData(0,0,w,canvas.height).data
    const results=[{area:0,edges:0},{area:0,edges:0}]
    for(let y=340;y<760;y++) {
      let prev=-1
      for(let x=45;x<w-35;x++){
        const i=(y*w+x)*4
        const r=data[i],g=data[i+1],b=data[i+2]
        if(r<65 || Math.abs(g-r)>4 || Math.abs(b-r)>4) { prev=-1;continue }
        const side=x<170?0:x>215?1:-1
        if(side>=0) {
          results[side].area++
          if(prev>=0 && Math.abs(r-prev)>22)results[side].edges++
        }
        prev=r
      }
    }
    return results
  },shot.toString('base64'))
}

export async function normalSmoke(page,url,capture) {
  await page.setViewportSize({width:390,height:915})
  const scene=await normalScene(page,url)
  try {
    await page.goto(url+'#/maps/editor/relief')
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1700)
    await page.mouse.click(97,878,{delay:75})
    await capture('normal-3d',2600)
    assert.equal(scene.seen.size,2)
    const [flat,detail]=await reliefPixels(page)
    console.log('Normal map comparison',flat,detail)
    assert.ok(flat.area>2200&&detail.area>2200)
    assert.ok(detail.edges>460 && detail.edges/detail.area>3*flat.edges/flat.area)
  } finally {await scene.close()}
}
