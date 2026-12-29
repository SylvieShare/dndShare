import assert from 'node:assert/strict'

// Only a local fixture can receive the deliberate concurrent edit.
export async function personalNotes(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/hero'
  const read=async()=>await (await page.request.get(endpoint)).json()
  const original=await read()
  const initial=original.data.values.notes
  const key='account:7:form:item:personal:hero:notes'
  const previous='account:7:form:personal:hero:notes'
  const moveToPrevious=async()=>page.evaluate(async({key,previous})=>{
    const db=await new Promise((ok,fail)=>{
      const req=indexedDB.open('dndshare-compose')
      req.onsuccess=()=>ok(req.result)
      req.onerror=()=>fail(req.error)
    })
    try{
      await new Promise((ok,fail)=>{
        const tx=db.transaction('records','readwrite')
        const store=tx.objectStore('records')
        const get=store.get(key)
        get.onsuccess=()=>{
          if(!get.result){tx.abort();return}
          store.add(get.result,previous)
          store.delete(key)
        }
        tx.oncomplete=ok
        tx.onabort=()=>fail(tx.error)
      })
    }finally{db.close()}
  },{key,previous})
  const stored=(lookup=key)=>page.evaluate(async key=>{
    const db=await new Promise((ok,fail)=>{
      const req=indexedDB.open('dndshare-compose')
      req.onsuccess=()=>ok(req.result)
      req.onerror=()=>fail(req.error)
    })
    try{
      return await new Promise((ok,fail)=>{
        const req=db.transaction('records').objectStore('records').get(key)
        req.onsuccess=()=>ok(JSON.parse(req.result??'null'))
        req.onerror=()=>fail(req.error)
      })
    }finally{db.close()}
  },lookup)
  const waitDraft=async value=>{
    for(let i=0;i<60;i++){
      const data=await stored()
      if(value===null?data===null:data?.fields.content===value)return data
      await page.waitForTimeout(100)
    }
    assert.fail('Unexpected personal draft: '+JSON.stringify(await stored()))
  }
  const waitPanel=async (inline,panel)=>{
    for(let i=0;i<60;i++){
      const data=await stored()
      if(data?.fields.content===inline && data.fields.panel===panel)return data
      await page.waitForTimeout(100)
    }
    assert.fail('Unexpected panel draft: '+JSON.stringify(await stored()))
  }
  const writes=()=>requests.filter(row=>row==='PATCH /char/hero/data').length
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:60});await page.waitForTimeout(650)}
  const open=async()=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===endpoint && r.ok())
    await page.goto(url+'#/char/hero?tab=journal')
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2600)
  }
  const edit=async suffix=>{
    await tap(95,264)
    await tap(305,385)
    await page.keyboard.press('End')
    await page.waitForTimeout(150)
    await page.keyboard.type(suffix,{delay:65})
  }
  await page.setViewportSize({width:390,height:915})
  await open()
  const expected='<p>'+initial+'!</p>'
  await edit('!')
  const first=await waitDraft(expected)
  assert.equal(first.base.content,initial)
  await tap(24,176)
  await tap(326,171)
  await capture('personal-tab-return')
  await moveToPrevious()
  await open()
  await capture('personal-draft-badge')
  assert.deepEqual(await stored(previous),first)
  assert.equal(await stored(),null)
  assert.equal(writes(),0)
  assert.equal((await read()).version,original.version)
  await tap(95,264)
  await capture('personal-restored')
  assert.deepEqual(await stored(),first)
  assert.equal(await stored(previous),null)
  const expandAndType=async(y,suffix)=>{
    await tap(341,y)
    await tap(334,744)
    await page.keyboard.press('End')
    await page.waitForTimeout(150)
    await page.keyboard.type(suffix,{delay:75})
  }
  await expandAndType(278,'?')
  const interrupted=await waitPanel(expected,'<p>'+initial+'!?</p>')
  await moveToPrevious()
  await open()
  await tap(95,264)
  await capture('personal-panel-restored')
  assert.equal(await stored(previous),null)
  assert.deepEqual(await stored(),interrupted)
  assert.equal(writes(),0)
  await tap(227,884)
  await capture('personal-panel-discard')
  await tap(251,478)
  await waitPanel(expected,undefined)
  await capture('personal-inline-preserved')
  assert.equal(writes(),0)
  const saved=page.waitForResponse(r=>r.url()===endpoint+'/data' && r.request().method()==='PATCH',{timeout:8500})
  await tap(321,514)
  assert.ok((await saved).ok())
  await waitDraft(null)
  const next=await read()
  assert.equal(next.version,original.version+1)
  assert.equal(next.data.values.notes,expected)
  await edit('?')
  await waitDraft('<p>'+initial+'!?</p>')
  await tap(245,490)
  await waitDraft(null)
  assert.equal(writes(),1)
  await edit('+')
  const inline='<p>'+initial+'!+</p>'
  await waitDraft(inline)
  await expandAndType(252,'2')
  const mine=await waitPanel(inline,'<p>'+initial+'!+2</p>')
  const remote='<p>Запись из другого окна</p>'
  const response=await page.request.patch(endpoint+'/data',{data:{
    baseVersion:next.version,mutationId:'fdd60b58-87f2-4e98-8e06-d9f7d365f17c',
    patches:[{op:'set',path:['values','notes'],value:remote}],
  }})
  assert.ok(response.ok())
  await open()
  await tap(95,264)
  await capture('personal-conflict')
  assert.deepEqual(await stored(),mine)
  assert.equal((await read()).data.values.notes,remote)
  assert.equal(writes(),2)
  await tap(290,884)
  await capture('personal-resumed')
  const rebased=await stored()
  assert.equal(rebased.base.content,remote)
  assert.deepEqual(rebased.fields,mine.fields)
  assert.equal((await read()).data.values.notes,remote)
  assert.equal(writes(),2)
  await tap(315,883)
  await waitPanel(mine.fields.panel,undefined)
  await capture('personal-panel-applied')
  assert.equal(writes(),2)
  const confirmed=page.waitForResponse(r=>r.url()===endpoint+'/data' && r.request().method()==='PATCH',{timeout:8500})
  await tap(321,514)
  assert.ok((await confirmed).ok())
  await waitDraft(null)
  const final=await read()
  assert.equal(final.version,original.version+3)
  assert.equal(final.data.values.notes,mine.fields.panel)
  assert.equal(writes(),3)
}
