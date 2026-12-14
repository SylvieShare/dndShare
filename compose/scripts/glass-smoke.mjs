import assert from 'node:assert/strict'
import {createHash} from 'node:crypto'

// Two unlit panes share their projected triangle. The nearer pane changes
// halfway across. Sorting faces by average depth loses half the mixture.
function panes() {
  const values=[]
  const a=Math.PI/6, b=Math.PI*42/180
  const right=[Math.cos(a),0,-Math.sin(a)]
  const down=[Math.sin(a)*Math.sin(b),-Math.cos(b),Math.cos(a)*Math.sin(b)]
  const eye=[Math.sin(a)*Math.cos(b),Math.sin(b),Math.cos(a)*Math.cos(b)]
  for(const sign of [-1,1]) for(const [u,v] of [[-1,-.8],[1,-.8],[0,1]]) {
    values.push(...right.map((r,i)=>r*u+down[i]*v+eye[i]*sign*u*.3+(i===1 ? .7 : 0)))
  }
  const bytes=Buffer.alloc(values.length*4)
  values.forEach((value,i)=>bytes.writeFloatLE(value,i*4))
  const json=JSON.stringify({
    asset:{version:'2.0'},scene:0,scenes:[{nodes:[0]}],nodes:[{mesh:0}],
    extensionsUsed:['KHR_materials_unlit'],
    meshes:[{primitives:[0,1].map(material=>({attributes:{POSITION:material},material}))}],
    materials:[[1,0,0,.5],[0,0,1,.5]].map(baseColorFactor=>({
      alphaMode:'BLEND',doubleSided:true,extensions:{KHR_materials_unlit:{}},
      pbrMetallicRoughness:{baseColorFactor}
    })),
    buffers:[{byteLength:bytes.length}],
    accessors:[0,1].map(bufferView=>{
      const points=values.slice(bufferView*9,bufferView*9+9)
      const bounds=fn=>[0,1,2].map(i=>fn(points[i],points[i+3],points[i+6]))
      return {bufferView,componentType:5126,type:'VEC3',count:3,min:bounds(Math.min),max:bounds(Math.max)}
    }),
    bufferViews:[0,1].map(i=>({buffer:0,byteOffset:i*36,byteLength:36}))
  })
  const data=Buffer.from(json.padEnd(Math.ceil(json.length/4)*4))
  const words=(...n)=>{const out=Buffer.alloc(4*n.length);n.forEach((v,i)=>out.writeUInt32LE(v,4*i));return out}
  return Buffer.concat([words(0x46546c67,2,28+data.length+bytes.length,data.length,0x4e4f534a),
    data,words(bytes.length,0x004e4942),bytes])
}

export async function glassSmoke(page,url,capture) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const uuid='00000000-0000-0000-0000-000000000026'
  const mesh=panes()
  const sha=createHash('sha256').update(mesh).digest('hex')
  const lodUrl='/api/maps/models/'+uuid+'/lod?sha='+sha
  const model={uuid,id:'glass',tileType:'object',name:'Стекло',width:1,height:1,maxHeight:2,
    lodUrl,assetBytes:{lod:mesh.length}}
  const base=await (await page.request.get(url+'api/maps/library')).json()
  const document={version:2,kind:'tiles',width:8,height:8,tiles:[],grid:{visible:false},objects:[
    {id:'panes',kind:'crate',modelId:uuid,x:4,y:4,rotation:0,scale:2.5}]}
  const map={...base,id:'glass',name:'Стекло',width:8,height:8,tileCount:0,objectCount:1,document}
  const routes=[
    [url+'api/maps/glass',r=>r.fulfill({json:map})],
    [url+'api/maps/models',r=>r.fulfill({json:[model]})],
    [new URL(lodUrl,url).href,r=>r.fulfill({contentType:'model/gltf-binary',body:mesh})]
  ]
  for (const [pattern,handler] of routes) await page.route(pattern,handler)
  try {
    await page.setViewportSize({width:390,height:915})
    await page.goto(url+'#/maps/editor/glass')
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1700)
    await page.mouse.click(97,878,{delay:75})
    await capture('glass-crossing',2000)
    const result=await page.evaluate(async encoded=>{
      const image=new Image()
      image.src='data:image/png;base64,'+encoded
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,canvas.width,canvas.height).data
      const counts=[0,0]
      for(let y=370;y<790;y++) for(let x=45;x<345;x++) {
        const i=(y*canvas.width+x)*4
        const r=pixels[i],g=pixels[i+1],b=pixels[i+2]
        if(g>22)continue
        if(x<192 && r>120 && b>58 && b<92)counts[0]++
        if(x>198 && b>120 && r>58 && r<92)counts[1]++
      }
      return counts
    },(await page.screenshot()).toString('base64'))
    assert.ok(result.every(v=>v>500),'Both halves should mix red and blue: '+JSON.stringify(result))
    assert.ok(Math.min(...result)/Math.max(...result)>.85,'Uneven coverage: '+JSON.stringify(result))
  } finally {
    for(const [pattern,handler] of routes)await page.unroute(pattern,handler)
  }
}

// A deliberately distinctive large tile is only partly revealed.
// Neither the model nor the attached object and illustration should be requested.
export async function groundSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const base=url+'api/public/sessions/DEMO/'
  const uuid='00000000-0000-0000-0000-000000000027'
  const lodUrl='/api/public/sessions/DEMO/map-models/'+uuid+'/lod?sha='+'1'.repeat(64)
  const model={uuid,id:'hidden',name:'Закрыто',width:8,height:6,tileType:'floor',maxHeight:4,
    lodUrl,assetBytes:{lod:500}}
  const state={fog:true,defaultVisibility:'hidden',zones:{reveal:'visible'},objects:{},tokens:[]}
  const document={version:2,kind:'tiles',width:8,height:6,grid:{visible:false},
    zones:[{id:'reveal',rects:[{x:1.5,y:2,width:3.125,height:2}]}],
    tiles:[{id:'secret',x:0,y:0,modelId:uuid,rotation:0,level:0}],
    objects:[{id:'hidden-object',x:2.5,y:2.5,modelId:uuid,placement:{tileId:'secret',point:0}}],
    decals:[{anchor:{id:'secret',kind:'tile'},imageUrl:'/api/maps/decals/hidden/image'}]}
  const map={id:'mask',name:'Разведка',revision:10,state,document}
  const recent=requests.length
  const routes=[
    [base+'map',r=>r.fulfill({json:{map,display:{visible:true}}})],
    [base+'map-models',r=>r.fulfill({json:[model]})]
  ]
  for (const [pattern,handler] of routes) await page.route(pattern,handler)
  try {
    await page.goto(url+'#/map-screen/DEMO')
    await page.reload()
    await page.waitForSelector('canvas')
    for (const type of ['plan','3d']) {
      if(type==='3d')await page.mouse.click(96,879,{delay:70})
      await capture('ground-'+type,1600)
      const patch=await page.evaluate(async encoded=>{
        const image=new Image()
        image.src='data:image/png;base64,'+encoded
        await image.decode()
        const canvas=document.createElement('canvas')
        canvas.width=image.width
        canvas.height=image.height
        const ctx=canvas.getContext('2d')
        ctx.drawImage(image,0,0)
        const raw=ctx.getImageData(0,0,image.width,image.height).data
        let min=390,max=0,count=0
        for(let y=230;y<735;y++)for(let x=20;x<370;x++){
          const i=(y*image.width+x)*4
          if(raw[i]===113 && raw[i+1]===104 && raw[i+2]===137){
            min=Math.min(min,x)
            max=Math.max(max,x)
            count++
          }
        }
        return {min,max,count}
      },(await page.screenshot()).toString('base64'))
      assert.ok(patch.count>1800,'No exposed terrain: '+JSON.stringify(patch))
      if(type==='plan') {
        assert.ok(patch.min>=90 && patch.min<=94 && patch.max>=217 && patch.max<=221,
          'Reveal was not clipped to eighths of a cell: '+JSON.stringify(patch))
      }
    }
    const calls=requests.slice(recent)
    assert.ok(!calls.some(s=>s.includes(uuid)||s.includes('decals/hidden')||s.includes('/maps/models')))
  } finally {
    for(const [pattern,handler] of routes)await page.unroute(pattern,handler)
    await page.goto(url+'#/sessions/table')
  }
}
