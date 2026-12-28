import assert from 'node:assert/strict'
import path from 'node:path'

async function localSheet(page,uuid,version,pending=false,blocked=false){
  const read=async()=>page.evaluate(async id=>{
    const get=req=>new Promise((resolve,reject)=>{
      req.onsuccess=()=>resolve(req.result)
      req.onerror=()=>reject(req.error)
    })
    const db=await get(indexedDB.open('dndshare-compose'))
    try{
      const records=db.transaction('records','readonly').objectStore('records')
      const [saved,pending]=await Promise.all(['sheet:'+id,'pending'].map(key=>get(records.get('account:7:'+key))))
      return {saved:JSON.parse(saved??'null'),pending:JSON.parse(pending??'[]').includes(id)}
    }finally{db.close()}
  },uuid)
  const deadline=Date.now()+12000
  let row
  do{
    row=await read()
    if(row.saved?.sheet?.version===version && row.pending===pending && !!row.saved.draft?.blocked===blocked)break
    await page.waitForTimeout(150)
  }while(Date.now()<deadline)
  assert.equal(row.saved?.sheet?.version,version,'Expected a refreshed owned sheet in IndexedDB')
  assert.equal(row.pending,pending)
  assert.equal(row.saved.draft?.edits?.length??0,pending?1:0)
  assert.equal(!!row.saved.draft?.blocked,blocked)
  return pending?row.saved.draft.edits[0]:row.saved.sheet
}

export async function roundTrip({page,vue,url,uuid,kind,dir,reopened,caseId=kind}){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const red=kind==='red'
  const tab=red?'personality':'journal'
  const api=url+'api/char/'+uuid
  const next=red?'Nova Echo':'Северный мост · '+kind
  const before=await localSheet(page,uuid,1)
  assert.deepEqual(before.data.values,reopened.data.values)
  await page.goto(url+'#/chars')
  await vue.goto(url+'char/'+uuid+'?tab='+tab)
  await vue.waitForTimeout(1700)
  const skip=vue.getByText('Пропустить',{exact:true})
  if(await skip.isVisible()){
    await skip.click()
    await skip.waitFor({state:'hidden',timeout:4500})
    await vue.waitForTimeout(500)
  }
  async function editVue(next){
    if(!red)await vue.mouse.click(653,216)
    const input=red?vue.getByPlaceholder('Имя / handle'):vue.locator('.desc-editor')
    await vue.screenshot({path:path.join(dir,'return-'+caseId+'-editor.png')})
    await input.waitFor({state:'visible',timeout:5000})
    const [reply]=await Promise.all([
      vue.waitForResponse(r=>r.url()===api+'/data'&&r.request().method()==='PATCH'&&
        r.request().postData().includes(next),{timeout:10000}),
      input.fill(next,{timeout:6000}).then(()=>vue.mouse.click(815,172)),
    ])
    assert.ok(reply.ok())
    await vue.waitForTimeout(900)
  }
  await editVue(next)
  const remote=await (await vue.request.get(api)).json()
  const expected=structuredClone(reopened.data)
  if(red)expected.values.identity.handle=next
  else {
    const notes=remote.data.values.notes
    assert.ok(notes===next || notes==='<p>'+next+'</p>','Unexpected Vue rich-text encoding')
    expected.values.notes=notes
  }
  assert.deepEqual(remote.data,expected)
  assert.equal(remote.version,reopened.version+1)
  const target=url+'#/char/'+uuid+'?tab='+tab
  await Promise.all([
    page.waitForResponse(r=>r.url()===api&&r.request().method()==='GET'&&r.ok(),{timeout:12000}),
    page.goto(target),
  ])
  const cached=await localSheet(page,uuid,remote.version)
  assert.deepEqual(cached.data,expected)
  await page.waitForTimeout(1500)
  await page.screenshot({path:path.join(dir,'return-'+caseId+'-online.png')})
  console.log('Round trip',caseId,before.version,remote.version)
  if(process.argv.includes('--dev'))return
  const clip=red?{x:22,y:208,width:178,height:29}:{x:29,y:256,width:245,height:30}
  const ink=await page.screenshot({clip})
  await page.waitForFunction(()=>navigator.serviceWorker.controller!==null,null,{timeout:15000})
  const context=page.context()
  // The wizard fixture originally intercepted the RED catalogue. The offline
  // tab must rely entirely on persisted data and the production service worker.
  if(red)await page.unroute(url+'api/cyberpunk-red/catalogue')
  const offline=await context.newPage()
  await offline.setViewportSize(page.viewportSize())
  const failures=[],responses=[]
  offline.on('pageerror',error=>failures.push(error.message))
  offline.on('response',response=>{
    if(response.ok() && response.url().startsWith(url+'api/'))responses.push(response.url())
  })
  try {
    await page.goto('about:blank')
    await context.setOffline(true)
    const shell=await offline.goto(target)
    assert.ok(shell?.fromServiceWorker(),'Cold navigation did not use the installed application')
    await offline.waitForSelector('canvas',{timeout:15000})
    await offline.waitForTimeout(3300)
    await offline.screenshot({path:path.join(dir,'return-'+caseId+'-offline.png')})
    assert.equal(await offline.evaluate(()=>navigator.onLine),false)
    assert.equal(offline.url(),target)
    assert.deepEqual(responses,[])
    assert.deepEqual(failures,[])
    assert.deepEqual((await localSheet(offline,uuid,remote.version)).data,expected)
    // Only the offline status row shifts the content down in the phone layout.
    const rendered=await offline.screenshot({clip:{...clip,y:clip.y+48}})
    assert.ok(ink.equals(rendered),'Changed text is not visible at the same position below the offline banner')
    await offline.mouse.click(125,48+(red?220:265))
    await offline.waitForTimeout(500)
    if(!red)await offline.mouse.click(122,435)
    await offline.keyboard.press('Control+a')
    await offline.keyboard.type('Nova Frost',{delay:40})
    await offline.waitForTimeout(600)
    await offline.screenshot({path:path.join(dir,'return-'+caseId+'-form.png')})
    await offline.mouse.click(red?67:318,48+(red?281:490))
    await offline.waitForTimeout(1100)
    await offline.screenshot({path:path.join(dir,'return-'+caseId+'-pending.png')})
    const edit=await localSheet(offline,uuid,remote.version,true)
    const field=red?['values','identity','handle']:['values','notes']
    assert.deepEqual(edit.before,[{path:field,exists:true,value:red?next:expected.values.notes}])
    assert.equal(edit.patches.length,1)
    assert.deepEqual(edit.patches[0].path,field)
    const changed=edit.patches[0].value
    if(red)assert.equal(changed,'Nova Frost')
    else assert.ok(['Nova Frost','<p>Nova Frost</p>'].includes(changed))
    const result=structuredClone(expected)
    if(red)result.values.identity.handle=changed
    else result.values.notes=changed
    await offline.reload()
    await offline.waitForSelector('canvas')
    await offline.waitForTimeout(2100)
    assert.deepEqual(await localSheet(offline,uuid,remote.version,true),edit)
    assert.deepEqual((await (await vue.request.get(api)).json()).data,expected)
    assert.deepEqual(responses,[])
    if(process.argv.includes('--wizard-conflict')){
      await editVue('Vue Delta')
      const concurrent=await (await vue.request.get(api)).json()
      assert.equal(concurrent.version,remote.version+1)
      const rival=structuredClone(expected)
      if(red)rival.values.identity.handle='Vue Delta'
      else {
        const updated=concurrent.data.values.notes
        assert.ok(['Vue Delta','<p>Vue Delta</p>'].includes(updated))
        rival.values.notes=updated
      }
      assert.deepEqual(concurrent.data,rival)
      const refused=offline.waitForResponse(r=>r.url()===api+'/data' && r.status()===409,{timeout:15000})
      await context.setOffline(false)
      await Promise.all([refused,offline.reload()])
      await offline.waitForTimeout(2100)
      await offline.screenshot({path:path.join(dir,'return-'+caseId+'-conflict.png')})
      assert.deepEqual((await (await vue.request.get(api)).json()).data,rival)
      const tap=async(x,y)=>{await offline.mouse.click(x,y,{delay:40});await offline.waitForTimeout(600)}
      assert.deepEqual(await localSheet(offline,uuid,remote.version,true,true),edit)
      await tap(69,red?146:219)
      await offline.screenshot({path:path.join(dir,'return-'+caseId+'-review.png')})
      if(kind==='grant'){
        const region={x:57,y:410,width:262,height:24}
        const plain=await offline.screenshot({clip:region})
        await tap(128,520)
        await offline.mouse.move(8,8)
        await offline.screenshot({path:path.join(dir,'return-grant-markup.png')})
        assert.ok(!plain.equals(await offline.screenshot({clip:region})))
        await tap(128,520)
        await offline.mouse.move(8,8)
        assert.ok(plain.equals(await offline.screenshot({clip:region})))
        assert.deepEqual(await localSheet(offline,uuid,remote.version,true,true),edit)
        for(const [width,height] of [[834,1100],[1440,980],[390,915]]){
          await offline.setViewportSize({width,height})
          await offline.waitForTimeout(650)
          await offline.screenshot({path:path.join(dir,'return-grant-review-'+width+'.png')})
        }
      }
      // A local decision should send one fresh mutation. A remote decision sends none.
      const keepLocal=!red
      const sent=[]
      offline.on('response',response=>{
        if(response.url()===api+'/data' && response.request().method()==='PATCH' && response.ok())
          sent.push(response.request().postDataJSON())
      })
      await tap(235,keepLocal?583:614)
      await offline.screenshot({path:path.join(dir,'return-'+caseId+'-confirm.png')})
      await tap(274,536)
      await offline.waitForTimeout(1400)
      await offline.screenshot({path:path.join(dir,'return-'+caseId+'-resolved.png')})
      const final=await (await vue.request.get(api)).json()
      assert.equal(final.version,concurrent.version+Number(keepLocal))
      assert.deepEqual(final.data,keepLocal?result:rival)
      const local=await localSheet(offline,uuid,final.version)
      assert.deepEqual(local.data,final.data)
      assert.equal(sent.length,Number(keepLocal))
      if(keepLocal){
        assert.notEqual(sent[0].mutationId,edit.id)
        assert.equal(sent[0].baseVersion,concurrent.version)
        assert.deepEqual(sent[0].patches,[{op:'set',path:field,value:changed}])
      }
      assert.deepEqual(failures,[])
      console.log('Concurrent edit resolved',kind,keepLocal?'local':'server')
      return
    }
    const sent=[]
    offline.on('response',response=>{
      if(response.url()===api+'/data' && response.request().method()==='PATCH' && response.ok())
        sent.push(response.request().postDataJSON())
    })
    await context.setOffline(false)
    await offline.reload()
    await offline.waitForSelector('canvas')
    const synced=await localSheet(offline,uuid,remote.version+1)
    assert.deepEqual(synced.data,result)
    assert.equal(sent.length,1)
    assert.equal(sent[0].baseVersion,remote.version)
    assert.equal(sent[0].mutationId,edit.id)
    // Local JSON stores nullable list-operation fields. HTTP omits them for a scalar set.
    assert.deepEqual(sent[0].patches,[{op:'set',path:field,value:changed}])
    await offline.waitForTimeout(1200)
    await offline.screenshot({path:path.join(dir,'return-'+caseId+'-synced.png')})
    const final=await (await vue.request.get(api)).json()
    assert.equal(final.version,remote.version+1)
    assert.deepEqual(final.data,result)
    assert.deepEqual(failures,[])
    assert.equal(sent.length,1)
  }finally{
    await offline.close()
    await context.setOffline(false)
  }
  console.log('Cold offline edit survived reload and synced once',caseId)
}
