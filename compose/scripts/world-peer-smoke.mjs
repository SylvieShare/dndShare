import assert from 'node:assert/strict'

// Independent browser storage and real editor controls on both sides of the same synthetic session.
export async function worldPeerSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const viewport={width:1440,height:980}
  await page.setViewportSize(viewport)
  const peer=await page.context().browser().newPage({locale:'ru-RU',viewport})
  const errors=[]
  peer.on('pageerror',error=>errors.push(error.message))
  const port=url+'#/sessions/table?view=locations&location=41'
  const root=url+'api/sessions/table'
  const writes=()=>requests.filter(r=>r.startsWith('PATCH /sessions/table/locations/41'))
  const read=async()=>await (await page.request.get(root+'/world')).json()
  async function load(tab){
    const ready=tab.waitForResponse(r=>r.url()===root+'/world' && r.ok())
    if(tab.url()===port)await tab.reload()
    else await tab.goto(port)
    await ready
    await tab.waitForTimeout(1400)
  }
  async function edit(tab,y,note){
    await tab.mouse.click(1315,y)
    await tab.waitForTimeout(560)
    await tab.mouse.click(597,498)
    await tab.keyboard.press('Control+a')
    await tab.keyboard.type(note,{delay:35})
    await tab.waitForTimeout(350)
  }
  async function save(tab){
    const done=tab.waitForResponse(r=>r.request().method()==='PATCH' && r.url().startsWith(root+'/locations/41?'),{timeout:8000})
    await tab.mouse.click(906,582)
    assert.ok((await done).ok())
    await tab.waitForTimeout(650)
  }
  async function check(npc,quest){
    const state=await read()
    const links=state.locations.find(l=>l.id===41).relations
    assert.equal(links.length,2)
    for(const [kind,id,expected] of [['npc',53,npc],['quest',61,quest]]){
      assert.equal(links.find(l=>l.type===kind && l.id===id).note,expected)
      const other=state[kind+'s'].find(r=>r.id===id)
      assert.equal(other.relations.find(l=>l.type==='location' && l.id===41).note,expected)
    }
  }
  try{
    await load(page)
    await load(peer)
    await edit(page,679,'Check the tide')
    await edit(peer,858,'Meet at dawn')
    await save(peer)
    await save(page)
    assert.equal(writes().length,2)
    await check('Check the tide','Meet at dawn')
    await capture('world-peer-merged')
    await load(peer)
    await edit(page,679,'Local note')
    await edit(peer,679,'Remote note')
    await save(peer)
    const refreshed=page.waitForResponse(r=>r.url()===root+'/world' && r.ok(),{timeout:8000})
    await page.mouse.click(906,582)
    await refreshed
    await capture('world-peer-conflict',900)
    const region=()=>page.screenshot({clip:{x:515,y:350,width:390,height:220}})
    const comparison=await region()
    await page.keyboard.press('Escape')
    await capture('world-peer-draft',650)
    assert.ok(!comparison.equals(await region()),'Conflict did not close')
    assert.equal(writes().length,3)
    await check('Remote note','Meet at dawn')
    await page.mouse.click(876,596) // Сравнить версии
    await page.waitForTimeout(600)
    await page.mouse.click(880,620) // Продолжить правку
    await capture('world-peer-reviewed',650)
    assert.equal(writes().length,3,'Review must not submit changes')
    await edit(peer,679,'Changed again')
    await save(peer)
    const reread=page.waitForResponse(r=>r.url()===root+'/world' && r.ok(),{timeout:8000})
    await page.mouse.click(906,582)
    await reread
    await capture('world-peer-again',850)
    assert.equal(writes().length,4)
    await check('Changed again','Meet at dawn')
    await page.mouse.click(880,620)
    await page.waitForTimeout(650)
    assert.equal(writes().length,4)
    await save(page)
    assert.equal(writes().length,5)
    await check('Local note','Meet at dawn')
    assert.deepEqual(errors,[])
  }finally{await peer.close()}
}
