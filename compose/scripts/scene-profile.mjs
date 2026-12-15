import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import {normalScene} from './normal-smoke.mjs'

// Characterize the complete Wasm editor on local synthetic scenes. No real API or account.
export async function sceneProfile(page,url,output,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const results=[]
  await page.setViewportSize({width:390,height:915})
  for (const [width,objects,detail=false] of [[10,8],[32,128],[64,512],[64,512,true]]) {
    const id='perf-'+width+(detail?'-relief':'')
    const scene=detail?await normalScene(page,url):null
    const base=await (await page.request.get(url+'api/maps/library')).json()
    const board=base.document
    const tile=board.tiles[0].modelId
    const actor=scene?.modelId??board.objects.find(obj=>obj.modelId).modelId
    board.width=board.height=width
    board.tiles=Array.from({length:width*width},(_,i)=>({id:'m'+i,x:i%width,y:Math.floor(i/width),modelId:tile,level:0}))
    board.objects=Array.from({length:objects},(_,n)=>{
      const i=(n*31+width+1)%(width*width)
      return {id:'p'+n,x:i%width+.5,y:Math.floor(i/width)+.5,modelId:actor,kind:'crate',
        scale:.9,rotation:0,placement:{tileId:'m'+i,point:0}}
    })
    Object.assign(base,{id,name:'Проверка '+width,width,height:width,tileCount:board.tiles.length,objectCount:objects})
    const endpoint=url+'api/maps/'+id
    const loader=r=>r.fulfill({json:base})
    await page.route(endpoint,loader)
    const start=requests.length
    await page.goto(url+'#/maps/editor/'+id)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2300)
    await page.mouse.click(97,878,{delay:75})
    await page.waitForTimeout(2100)
    const initial=await page.screenshot({path:path.join(output,id+'-before.png')})
    await page.mouse.click(126,878,{delay:75})
    await page.waitForTimeout(600)
    for (let trial=1;trial<=2;trial++) {
      await page.mouse.move(90,525)
      await page.mouse.down()
      await page.evaluate(()=>{
        window.sample=[]
        window.measuring=true
        let last=performance.now()
        function sample(now){
          if(!window.measuring)return
          if(now>last)window.sample.push(now-last)
          last=now
          requestAnimationFrame(sample)
        }
        requestAnimationFrame(sample)
      })
      const before=performance.now()
      for (let i=1;i<=28;i++) {
        await page.mouse.move(90+i*7,525+Math.round(28*Math.sin(i/9)))
        await page.waitForTimeout(12)
      }
      await page.mouse.up()
      const elapsed=Math.round(performance.now()-before)
      const intervals=await page.evaluate(()=>{
        window.measuring=false
        return window.sample.slice(1).sort((a,b)=>a-b)
      })
      assert.ok(intervals.length>2)
      const percentile=p=>Math.round(intervals[Math.floor((intervals.length-1)*p)])
      const row={width,tiles:board.tiles.length,objects,detail,trial,elapsedMs:elapsed,animationCallbacks:intervals.length,
        p50Ms:percentile(.5),p95Ms:percentile(.95),maxMs:percentile(1)}
      console.log(JSON.stringify(row))
      results.push(row)
      await page.waitForTimeout(750)
    }
    const final=await page.screenshot({path:path.join(output,id+'-after.png')})
    assert.ok(!initial.equals(final))
    assert.ok(!requests.slice(start).some(r=>!r.startsWith('GET ')))
    if (scene) {
      assert.ok(scene.seen.has(1),'Detailed benchmark is missing the model with the normal texture')
      await scene.close()
    }
    await page.unroute(endpoint,loader)
  }
  fs.writeFileSync(path.join(output,'scene-profile.json'),JSON.stringify(results,null,2))
}
