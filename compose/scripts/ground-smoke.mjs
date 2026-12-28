import assert from 'node:assert/strict'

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
    {
      await capture('ground-3d',1600)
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
      const cell=(390-40)/8
      assert.ok(Math.abs(patch.min-(20+1.5*cell))<=1 && Math.abs(patch.max-(20+4.625*cell))<=2,
        'Reveal was not clipped to eighths of a cell: '+JSON.stringify(patch))
    }
    const calls=requests.slice(recent)
    assert.ok(!calls.some(s=>s.includes(uuid)||s.includes('decals/hidden')||s.includes('/maps/models')))
  } finally {
    for(const [pattern,handler] of routes)await page.unroute(pattern,handler)
    await page.goto(url+'#/sessions/table')
  }
}
