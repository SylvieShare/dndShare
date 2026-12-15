import assert from 'node:assert/strict'

// Fixed synthetic party. Only reset the camera input from the preceding drag test.
export async function storyBlocksSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:834,height:1100})
  const chapters=url+'api/sessions/table/chapter-graph'
  const fixed=async route=>{
    const response=await route.fetch()
    const graph=await response.json()
    graph.chapters[0].positionX=20
    graph.chapters[0].positionY=10
    await route.fulfill({response,json:graph})
  }
  await page.route(chapters,fixed)
  const start=requests.length
  try {
    await page.goto(url+'#/sessions/table')
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1700)
    async function enter(x,y) {
      await page.mouse.dblclick(x,y,{delay:55})
      await page.waitForTimeout(1300)
    }
    async function mutate(path,x,y) {
      const response=page.waitForResponse(r=>r.request().method()==='PATCH' &&
        r.url()===url+'api/sessions/table/'+path,{timeout:8500})
      await page.mouse.click(x,y)
      const done=await response
      assert.ok(done.ok())
      await page.waitForTimeout(1100)
      return done.request().postDataJSON()
    }
    await enter(255,213)
    await enter(268,417)
    await capture('story-blocks')
    assert.ok(requests.slice(start).includes('GET /sessions/table/scenes/11/block-graph'))
    // The tablet fits this graph at 1:1, with the first card at (136,346).
    // Only the right edge is draggable. A cancelled drag must not mutate
    // either the server document or pending positions.
    const writes=()=>requests.slice(start).filter(r=>r.startsWith('PATCH /sessions/table/'))
    const card=url+'api/sessions/table/scenes/11/items/71'
    const graph=url+'api/sessions/table/scenes/11/block-graph'
    const item=async()=>(await (await page.request.get(graph)).json()).items.find(row=>row.id===71)
    const original=await item()
    const drag=async(x,end,y=400)=>{
      await page.mouse.move(x,y)
      await page.mouse.down()
      await page.mouse.move(end,y,{steps:10})
      await page.waitForTimeout(300)
    }
    const finish=async(width)=>{
      const response=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===card,{timeout:8500})
      await page.mouse.up()
      const saved=await response
      assert.ok(saved.ok())
      assert.deepEqual(saved.request().postDataJSON(),{width})
      assert.deepEqual(await item(),{...original,width})
      await page.waitForTimeout(700)
    }
    await drag(435,394)
    await capture('story-width-preview',120)
    assert.deepEqual(writes(),[])
    await page.keyboard.press('Escape')
    await page.waitForTimeout(250)
    await page.mouse.up()
    await page.waitForTimeout(300)
    assert.deepEqual(writes(),[])
    await drag(435,316)
    await finish(220)
    await capture('story-width-min')
    await drag(355,435)
    await finish(300)
    assert.deepEqual(writes(),Array(2).fill('PATCH /sessions/table/scenes/11/items/71'))
    await enter(583,400)
    await page.mouse.click(269,436)
    await capture('story-lines')
    const edited=await mutate('scenes/11/items/72',614,928)
    assert.equal(edited.dataChanged,true)
    assert.ok(!('title' in edited || 'width' in edited || 'materialId' in edited))
    assert.equal(edited.materialChanged,false)
    assert.deepEqual(edited.data.rows.map(r=>r.left),['Страж','Мирра'])
    assert.equal(edited.data.rows[1].color,'#5cb0e8')
    await page.mouse.click(286,665)
    await capture('story-import',1150)
    const battle=await mutate('encounter',192,529)
    const rows=battle.patches.find(row=>row.path[0]==='combatants').value
    assert.equal(rows.filter(row=>row.override?.name==='Рыбак').length,2)
    assert.equal(rows.filter(row=>row.itemId===142).length,1)
    assert.ok(rows.some(row=>row.uid==='npc-1'))
    assert.ok(rows.filter(row=>row.override?.name==='Рыбак').every(row=>
      row.position==='reserve'&&row.override.hp===13 && row.hpCurrent===8 && row.override.ac===12))
    assert.equal(new Set(rows.map(row=>row.uid)).size,rows.length)
    await capture('story-reserve')
    assert.equal(requests.slice(start).filter(r=>r==='PATCH /sessions/table/encounter').length,1)
  } finally {await page.unroute(chapters,fixed)}
}
