import assert from 'node:assert/strict'
import {applyDocumentPatches} from '../../frontend/src/shared/lib/documentPatch.js'

// This isolated map is never written to a real account. Inspect the persisted
// draft instead of inferring success from a click or a canvas frame.
export async function editorSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const board=await (await page.request.get(url+'api/maps/library')).json()
  const id='studio'
  board.id=id
  board.name='Проверка редактора'
  const endpoint=url+'api/maps/'+id
  const sent=[]
  const serve=async route=>{
    if(route.request().method()==='PATCH'){
      const input=route.request().postDataJSON()
      sent.push(input)
      if(input.baseVersion!==board.revision) return route.fulfill({status:409,json:{}})
      Object.assign(board,applyDocumentPatches(structuredClone(board),input.patches))
      return route.fulfill({json:{mutationId:input.mutationId,patches:input.patches,
        fromVersion:board.revision,version:++board.revision}})
    }
    assert.equal(route.request().method(),'GET')
    await route.fulfill({json:board})
  }
  await page.route(endpoint,serve)
  const read=(key="map:")=>page.evaluate(async key=>new Promise((resolve,reject)=>{
    const task=indexedDB.open('dndshare-compose',1)
    task.onerror=()=>reject(task.error)
    task.onsuccess=()=>{
      const db=task.result
      const getter=db.transaction('records').objectStore('records').get(key)
      getter.onsuccess=()=>{db.close();resolve(getter.result?JSON.parse(getter.result):null)}
      getter.onerror=()=>{db.close();reject(getter.error)}
    }
  }),'account:7:'+key+id)
  const waitDraft=async count=>{
    for (let i=0;i<42;i++){
      const saved=await read()
      if(saved && !saved.sending && !saved.conflict && (saved.draft.edits?.length??0)===count)
        return saved.draft.edits??[]
      await page.waitForTimeout(140)
    }
    await capture('editor-failure',0)
    throw Error('Expected '+count+' changes in the map draft')
  }
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:65});await page.waitForTimeout(530)}
  const reload=async(width,height)=>{
    await page.setViewportSize({width,height})
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1950)
  }
  async function drag(from,to,delay,preview,escape=false) {
    await page.mouse.move(...from)
    await page.mouse.down()
    await page.waitForTimeout(delay)
    await page.mouse.move(...to,{steps:10})
    await capture(preview,260)
    if(escape) {
      await page.keyboard.press('Escape')
      await page.waitForTimeout(280)
    }
    await page.mouse.up()
    await page.waitForTimeout(740)
  }
  const start=requests.length
  try {
    await page.goto(url+'#/maps/editor/'+id)
    await reload(390,915)
    await capture('editor-iso',160)
    await waitDraft(0)
    await tap(352,876)
    await capture('editor-top',200)
    const source=[143,419],target=[103,419]
    await drag(source,target,690,'editor-drag-cancel',true)
    await waitDraft(0)
    await drag(source,[24,420],690,'editor-drag-outside')
    await waitDraft(0)
    await drag(source,target,690,'editor-drag-position')
    const [move]=await waitDraft(1)
    assert.deepEqual(move.path,['document'])
    assert.equal(move.value.tiles[0].id,'0')
    assert.deepEqual([move.value.tiles[0].x,move.value.tiles[0].y],[0,1])
    assert.deepEqual(move.value.objects,board.document.objects)
    await page.keyboard.press('Control+z')
    await waitDraft(0)
    await page.keyboard.press('Control+y')
    await waitDraft(1)
    await page.keyboard.press('Control+z')
    await waitDraft(0)
    await tap(352,876)
    // Select two tiles by their screen bounds. The phone tool and desktop
    // modifier both operate on the same IDs without submitting a map edit.
    await tap(352,876)
    await tap(37,680)
    await capture('selection-phone')
    await drag([139,416],[168,426],100,'selection-frame')
    await capture('selection-group')
    await waitDraft(0)
    await tap(134,148)
    await capture('selection-area')
    await tap(277,570)
    const [region]=await waitDraft(1)
    assert.deepEqual(region.path,['document','areas'])
    assert.deepEqual(region.value.at(-1).tileIds,['0','1'])
    assert.equal(region.value.at(-1).color,'#8b5cf6')
    await page.keyboard.press('Control+z')
    await waitDraft(0)
    await page.keyboard.down('Control')
    try { await drag([139,416],[168,426],80,'selection-keyboard') }
    finally { await page.keyboard.up('Control') }
    await page.keyboard.press('Control+c')
    await capture('selection-target',420)
    await tap(103,419)
    const [copy]=await waitDraft(1)
    assert.deepEqual(copy.path,['document'])
    assert.equal(copy.value.tiles.length,board.document.tiles.length+2)
    const clones=copy.value.tiles.slice(-2)
    assert.deepEqual(clones.map(t=>[t.x,t.y]),[[0,1],[1,1]])
    assert.equal(new Set(copy.value.tiles.map(t=>t.id)).size,copy.value.tiles.length)
    assert.deepEqual(copy.value.objects,board.document.objects)
    await capture('selection-copy')
    await page.keyboard.press('Delete')
    await capture('selection-delete',470)
    await tap(277,524)
    const [,removal]=await waitDraft(2)
    assert.deepEqual(removal.value,board.document)
    await page.keyboard.press('Control+z')
    await waitDraft(1)
    await page.keyboard.press('Control+z')
    await waitDraft(0)
    await page.keyboard.press('Escape')
    await tap(352,876)
    await tap(39,611)
    await capture('editor-performance')
    await page.keyboard.press('Escape')
    await reload(1440,980)
    await capture('editor-shelf')
    await drag([202,282],[807,245],110,'editor-shelf-preview')
    const [created]=await waitDraft(1)
    assert.equal(created.op,'insert')
    assert.deepEqual(created.path.slice(0,2),['document','tiles'])
    assert.deepEqual([created.value.x,created.value.y],[0,0])
    assert.equal(created.value.modelId,board.document.tiles[0].modelId)
    await page.keyboard.press('Control+z')
    await waitDraft(0)
    await tap(200,282)
    await page.keyboard.press('r')
    await page.keyboard.press('t')
    await page.waitForTimeout(460)
    await tap(807,245)
    const [turned]=await waitDraft(1)
    assert.equal(turned.value.rotation,90)
    assert.equal(turned.value.mirrored,true)
    await page.keyboard.press('Control+z')
    await waitDraft(0)
    await page.keyboard.press('Escape')
    await page.mouse.move(890,510)
    await page.mouse.wheel(0,-120)
    await page.waitForTimeout(480)
    await page.keyboard.down('ArrowLeft')
    await page.waitForTimeout(245)
    await page.keyboard.up('ArrowLeft')
    await page.waitForTimeout(700)
    await capture('editor-pan',250)
    assert.equal(requests.slice(start).filter(r=>r.startsWith('PATCH /maps/')).length,0)
    await waitDraft(0)
    assert.equal(sent.length,0)
    await reload(390,915)
    const revision=board.revision
    const original=structuredClone(board.document)
    const close=async()=>{await page.keyboard.press('Escape');await page.waitForTimeout(360)}
    await tap(39,542)
    await capture('editor-preferences')
    assert.equal(await read('map-autosave:'),null)
    await tap(300,328)
    await capture('editor-enable')
    assert.equal(await read('map-autosave:'),true)
    await close()
    await tap(352,876)
    await drag(source,target,690,'editor-auto-place')
    await waitDraft(1)
    // Moving again pauses the timer even when a finger is held past its deadline.
    await drag(target,[123,419],2240,'editor-auto-hold')
    await waitDraft(2)
    assert.equal(sent.length,0)
    await capture('editor-local',50)
    await waitDraft(0)
    await capture('editor-saved')
    assert.equal(sent.length,1)
    assert.equal(sent[0].baseVersion,revision)
    assert.equal(sent[0].patches.length,2)
    assert.equal(board.document.tiles[0].x,1)
    await page.keyboard.press('Control+z')
    await waitDraft(1)
    await waitDraft(0)
    await capture('editor-undo-saved')
    assert.equal(sent.length,2)
    assert.equal(sent[1].baseVersion,revision+1)
    assert.notEqual(sent[0].mutationId,sent[1].mutationId)
    assert.equal(board.document.tiles[0].x,0)
    await page.keyboard.press('Control+y')
    await waitDraft(1)
    await reload(390,915)
    await waitDraft(1)
    await capture('editor-recovered')
    await page.waitForTimeout(2300)
    assert.equal(sent.length,2)
    assert.equal(board.document.tiles[0].x,0)
    await tap(44,34)
    await capture('editor-exit')
    assert.equal(new URL(page.url()).hash,'#/maps/editor/'+id)
    await close()
    await waitDraft(1)
    await page.keyboard.press('Control+z')
    await waitDraft(0)
    await tap(39,542)
    await tap(300,328)
    assert.equal(await read('map-autosave:'),null)
    await close()
    await tap(352,876)
    await drag(target,source,690,'editor-no-auto')
    await waitDraft(1)
    await page.waitForTimeout(2180)
    assert.equal(sent.length,2)
    await tap(257,30)
    await waitDraft(0)
    assert.equal(sent.length,3)
    assert.equal(sent[2].baseVersion,revision+2)
    assert.deepEqual(board.document,original)
    await page.goto(url+'#/maps')
  } finally {await page.unroute(endpoint,serve)}
}
