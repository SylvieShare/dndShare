import assert from 'node:assert/strict'

export async function worldImage(page,url,snapshot,requests){
  const engine=page.context().browser().browserType().name()
  const capture=(label,delay)=>snapshot(engine+'-'+label,delay)
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const base=url+'api/sessions/table/'
  const world=base+'world'
  const actor=url+'#/sessions/table?view=npcs&npc=53'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:65});await page.waitForTimeout(600)}
  const writes=()=>requests.filter(path=>path.startsWith('PATCH /sessions/table/'))
  const uploads=url+'api/storage/images/'
  const image=await page.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=300
    canvas.height=100
    const ctx=canvas.getContext('2d')
    for(const [x,color] of [[0,'#ef3738'],[100,'#39ca70'],[200,'#456cee']]){
      ctx.fillStyle=color
      ctx.fillRect(x,0,100,100)
    }
    return canvas.toDataURL('image/png').split(',')[1]
  })
  let portraitReads=0
  let cold=null
  async function overlap(kind){
    if(!cold)return
    cold.starts[kind]??=performance.now()
    if(Object.keys(cold.starts).length===2)cold.ready.resolve()
    await cold.ready.promise
  }
  await page.route(base+'materials',async route=>{
    await overlap('materials')
    await route.continue()
  })
  await page.route(uploads+'*',route=>{
    if(route.request().url()===uploads+'9201')portraitReads++
    return route.fulfill({contentType:'image/png',body:Buffer.from(image,'base64')})
  })
  let focus=false
  const scopes=[]
  await page.route(world,async route=>{
    await overlap('world')
    const response=await route.fetch()
    const json=await response.json()
    const npc=json.npcs.find(row=>row.id===53)
    if(npc.imageId){
      npc.imageUrl='/api/storage/images/'+npc.imageId
      npc.imageCatalogKey='npc-port'
      if(focus)npc.imageFocalX=0
    }
    await route.fulfill({response,json})
  })
  await page.route(url+'api/session-images*',route=>{
    scopes.push(new URL(route.request().url()).searchParams.get('scope'))
    return route.fulfill({json:{images:[{id:9201,label:'Страж',categoryLabel:'Порт',url:'/api/storage/images/9201'}]}})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===world && r.ok(),{timeout:10000})
  await page.goto(actor)
  await ready
  assert.equal(page.url(),actor)
  await page.waitForSelector('canvas')
  await capture('world-portrait-before',1600)
  await tap(138,566)
  await capture('world-portrait-menu',250)
  await tap(211,629)
  await capture('world-portrait-picker',250)
  assert.deepEqual(scopes,['npc'])
  assert.deepEqual(writes(),[])
  const before=await (await page.request.get(world)).json()
  const original=before.npcs.find(row=>row.id===53)
  const endpoint=base+'npcs/53?expectedVersion='+original.editVersion
  const save=()=>page.waitForResponse(r=>r.url()===endpoint&&r.request().method()==='PATCH',{timeout:8500})
  await page.route(endpoint,route=>route.abort('failed'),{times:1})
  const failed=page.waitForEvent('requestfailed',{predicate:r=>r.url()===endpoint,timeout:8500})
  await tap(189,495)
  await failed
  await capture('world-portrait-failed',300)
  assert.deepEqual(writes(),[])
  assert.deepEqual(await (await page.request.get(world)).json(),before)
  // Another editor changes the role while this catalogue stays open.
  const role='Капитан'
  assert.ok((await page.request.patch(endpoint,{data:{role,relations:original.relations}})).ok())
  const sent=save()
  await tap(189,508)
  const changed=await sent
  assert.ok(changed.ok())
  const body=changed.request().postDataJSON()
  assert.equal(body.role,role)
  assert.deepEqual(body.relations,original.relations)
  assert.deepEqual([body.imageId,body.imageFocalX,body.imageFocalY],[9201,.5,.5])
  assert.ok(!('imageUrl' in body || 'imageCatalogKey' in body))
  async function checkFocalColor(red){
    for(const [x,y] of [[121,320],[137,560]]){
      const deadline=Date.now()+7000
      while(true){
        const shot=await page.screenshot({clip:{x,y,width:4,height:4}})
        const rgb=await page.evaluate(async data=>{
          const img=new Image()
          img.src='data:image/png;base64,'+data
          await img.decode()
          const ctx=document.createElement('canvas').getContext('2d')
          ctx.drawImage(img,0,0)
          return Array.from(ctx.getImageData(1,1,1,1).data)
        },shot.toString('base64'))
        if(red?rgb[0]>215&&rgb[1]<85:rgb[0]<90&&rgb[1]>170)break
        assert.ok(Date.now()<deadline,JSON.stringify({x,y,rgb,red}))
        await page.waitForTimeout(100)
      }
    }
  }
  await checkFocalColor(false)
  await capture('world-portrait-changed',150)
  focus=true
  const warm=portraitReads
  const started=performance.now()
  cold={starts:{},ready:Promise.withResolvers()}
  const timeout=setTimeout(()=>cold?.ready.resolve(),4500)
  await page.reload()
  await page.waitForSelector('canvas')
  await checkFocalColor(true)
  clearTimeout(timeout)
  const {world:worldAt,materials:materialsAt}=cold.starts
  cold=null
  assert.ok(Math.abs(worldAt-materialsAt)<4000,'World and materials were loaded serially')
  assert.equal(portraitReads-warm,1,'List and detail should share one image fetch')
  console.log(engine,'Cold portrait visible in both views (ms)',Math.round(performance.now()-started),
    'parallel requests started apart (ms)',Math.round(Math.abs(worldAt-materialsAt)))
  await capture('world-portrait-focus',150)
  await tap(138,566)
  await capture('world-portrait-clear-menu',200)
  await tap(199,667)
  await capture('world-portrait-remove',200)
  await tap(203,507)
  assert.equal((await (await page.request.get(world)).json()).npcs.find(row=>row.id===53).imageId,9201)
  await tap(138,566)
  await tap(199,667)
  const removed=save()
  await tap(289,504)
  const result=await removed
  assert.ok(result.ok())
  const clear=result.request().postDataJSON()
  assert.deepEqual([clear.imageId,clear.imageFocalX,clear.imageFocalY],[null,.5,.5])
  assert.deepEqual(clear.relations,original.relations)
  assert.equal(clear.role,role)
  assert.equal(writes().length,3)
  await capture('world-portrait-cleared',300)
  await page.goto(url+'#/sessions/table?view=locations&location=41')
  await capture('world-image-location',1200)
  await tap(137,535)
  await tap(195,600)
  await capture('world-place-picker')
  assert.deepEqual(scopes,['npc','story'])
  const place=page.waitForResponse(r=>r.url().startsWith(base+'locations/41?expectedVersion=')&&r.request().method()==='PATCH',{timeout:8500})
  await tap(201,494)
  const updated=await place
  assert.ok(updated.ok())
  const location=updated.request().postDataJSON()
  assert.equal(location.imageId,9201)
  assert.ok(!('imageFocalX' in location || 'imageFocalY' in location))
  await page.goto(url+'#/sessions/table?view=quests&quest=61')
  await capture('world-image-quest',1200)
  await tap(344,497)
  await capture('world-quest-status')
  await tap(297,503)
  await capture('world-quest-options',200)
  const quest=before.quests.find(row=>row.id===61)
  const destination=base+'quests/61?expectedVersion='+quest.editVersion
  const reward='Новая награда'
  assert.ok((await page.request.patch(destination,{data:{reward,relations:quest.relations}})).ok())
  await tap(118,699)
  const completed=page.waitForResponse(r=>r.url()===destination&&r.request().method()==='PATCH',{timeout:8500})
  await tap(258,552)
  const reply=await completed
  assert.ok(reply.ok())
  const fields=reply.request().postDataJSON()
  assert.equal(fields.status,'completed')
  assert.equal(fields.reward,reward)
  for(const key of ['goal','condition','notes','consequences','relations'])assert.deepEqual(fields[key],quest[key])
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('world-quest-saved',1600)
  assert.ok(page.url().endsWith('?view=quests&quest=61'))
  assert.equal((await (await page.request.get(world)).json()).quests.find(row=>row.id===61).status,'completed')
  for(const width of [834,1440]){
    await page.setViewportSize({width,height:980})
    await capture('world-quest-'+width,850)
    assert.ok(page.url().endsWith('?view=quests&quest=61'))
  }
  assert.equal(writes().length,6)
  console.log(engine,'Verified NPC retry, focal point, clear, location and concurrent quest status')
}
