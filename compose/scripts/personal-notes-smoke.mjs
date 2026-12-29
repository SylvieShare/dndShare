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
    assert.fail('Unexpected personal draft tail: '+JSON.stringify((await stored())?.fields.content.slice(-175)))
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

  // More than ten phone screens, with equal link labels and distinct targets.
  const link=id=>'<a href="/handbook/item/'+id+'?sourceVersionId=1">посох</a>'
  const lines=Array.from({length:175},(_,i)=>'<p>Запись '+(i+1)+
    '. На дороге стояла телега. Ключ от северной башни остался у хранителя.</p>').join('')
  const html='<p>Взять '+link(233)+'</p>'+lines+'<p>Вернуть '+link(232)+' в зал</p>'
  const seed=await page.request.patch(endpoint+'/data',{data:{
    baseVersion:final.version,mutationId:'536ad07b-f167-4a2d-b11e-da0a73b81234',
    patches:[{op:'set',path:['values','notes'],value:html}],
  }})
  assert.ok(seed.ok())
  const bottom=async()=>{
    await page.mouse.move(364,447)
    await page.mouse.wheel(0,14000)
    await page.waitForTimeout(1200)
  }
  await open()
  await bottom()
  await capture('personal-long-bottom')
  // An unchanged group of lines above the final link identifies the scroll position.
  const region={x:34,y:284,width:314,height:190}
  const beforeLink=await page.screenshot({clip:region})
  await tap(165,733)
  await capture('personal-long-edit')
  await tap(280,578)
  await page.keyboard.press('Control+End')
  await page.waitForTimeout(200)
  await page.keyboard.press('ArrowDown')
  await page.waitForTimeout(120)
  await page.keyboard.press('End')
  await page.waitForTimeout(150)
  await page.keyboard.type('!')
  const changed=html.replace(' в зал</p>',' в зал!</p>')
  await waitDraft(changed)
  await open()
  await tap(350,245)
  await capture('personal-long-restored')
  assert.equal((await read()).data.values.notes,html)
  const write=page.waitForResponse(r=>r.url()===endpoint+'/data' && r.request().method()==='PATCH',{timeout:8500})
  await tap(320,738)
  assert.ok((await write).ok())
  await waitDraft(null)
  assert.equal((await read()).data.values.notes,changed)
  await bottom()
  await tap(115,734)
  await page.waitForURL(u=>u.hash==='#/handbook/item/232?sourceVersionId=1',{timeout:6000})
  await capture('personal-note-link')
  await page.goBack()
  await page.waitForURL(u=>u.hash==='#/char/hero?tab=journal',{timeout:6000})
  await page.mouse.move(20,16)
  await capture('personal-back-from-link',1800)
  assert.ok(beforeLink.equals(await page.screenshot({clip:region})),'The journal did not return to the same lines')
  assert.equal(writes(),5)
}
