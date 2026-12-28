import assert from 'node:assert/strict'
import fs from 'node:fs'

export async function paletteSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/maps/models'
  const rows=await (await page.request.get(endpoint)).json()
  const floor=rows[0]
  const cube=rows[1]
  const original=await (await page.request.get(url+cube.lodUrl.slice(1))).body()
  const writes=()=>requests.filter(name=>name.startsWith('PATCH /maps/')).length
  const start=writes()
  cube.renderUrl=cube.lodUrl.replace('/lod?','/render?')
  const fallback=url+cube.renderUrl.slice(1)
  const preview='/api/maps/models/'+floor.uuid+'/preview?sha='+'c'.repeat(64)
  Object.assign(floor,{collection:'hall',category:'floor',code:'FL-2',groupName:'Каменный пол',previewUrl:preview})
  const variant=(n,name,extra)=>({...floor,uuid:'00000000-0000-0000-0000-'+String(n).padStart(12,'0'),
    id:'variant-'+n,variantCode:'FL-'+n,name,previewUrl:null,...extra})
  const glow={behaviour:{defaultLights:[{enabled:false}]}}
  const lit=variant(102,'С фонарём',{hasDecor:true,...glow})
  rows.push(lit,variant(101,'Пустой зал',{}),variant(103,'Тайная комната',{hidden:true}),
    variant(104,'Журчащий ручей',{tileType:'wall-angle',category:'water',code:'W',groupName:'Ручьи'}),
    variant(105,'Крепостная стена',{tileType:'wall-straight',category:'wall',code:'B',groupName:'Стены замка'}),
    variant(106,'Башня',{tileType:'wall-angle',category:'wall',code:'B',groupName:'Стены замка'}),
    variant(107,'Настил',{collection:'port',collectionName:'Порт'}))
  let previews=0,render=0,broken=0
  await page.route(endpoint,r=>r.fulfill({json:rows}))
  await page.route(url+preview.slice(1),r=>{
    previews++
    return r.fulfill({contentType:'image/webp',body:fs.readFileSync(new URL('../shared/content/illustrations/map_category_bridge.webp',import.meta.url))})
  })
  await page.route(url+cube.lodUrl.slice(1),r=>{
    broken++
    return r.fulfill({contentType:'model/gltf-binary',body:Buffer.from('bad')})
  })
  await page.route(fallback,r=>{
    render++
    return r.fulfill({contentType:'model/gltf-binary',body:original})
  })
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url+'#/maps/editor/library')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('palette-floor',2600)
  const clip={x:89,y:408,width:118,height:102}
  const thumbnail=await page.screenshot({clip})
  const swatch={x:846,y:312,width:86,height:76}
  const model=await page.screenshot({clip:swatch})
  assert.ok(previews>0)
  assert.ok(broken>0&&render>0)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:70})
    await page.waitForTimeout(600)
  }
  await tap(170,329)
  await capture('palette-walls')
  await tap(228,330)
  await capture('palette-water')
  await tap(107,329)
  await tap(295,271)
  await capture('palette-filter')
  await tap(718,425)
  await tap(697,514)
  await tap(902,643)
  await capture('palette-filtered')
  await tap(139,462)
  await tap(807,245)
  await capture('palette-choice')
  const edits=()=>page.evaluate(()=>new Promise((resolve,reject)=>{
    const task=indexedDB.open('dndshare-compose')
    task.onerror=()=>reject(task.error)
    task.onsuccess=()=>{
      const db=task.result
      const getter=db.transaction('records').objectStore('records').get('account:7:map:library')
      getter.onsuccess=()=>{db.close();resolve(JSON.parse(getter.result).draft.edits??[])}
      getter.onerror=()=>reject(getter.error)
    }
  }))
  const [tile]=await edits()
  assert.equal(tile?.value?.modelId,lit.uuid)
  await page.keyboard.press('Control+z')
  await page.waitForTimeout(700)
  assert.deepEqual(await edits(),[])
  const counts=[previews,render]
  const offline=r=>r.abort('internetdisconnected')
  await page.route(endpoint,offline)
  await page.route(url+'api/maps/library',offline)
  await page.route(url+cube.lodUrl.slice(1),offline)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('palette-offline',2700)
  assert.deepEqual([previews,render],counts)
  assert.ok((await page.screenshot({clip})).equals(thumbnail),'Cached thumbnail changed')
  assert.ok((await page.screenshot({clip:swatch})).equals(model),'Cached geometry changed')
  assert.equal(writes(),start)
  await page.setViewportSize({width:390,height:915})
  await tap(36,99)
  await capture('palette-phone')
}
