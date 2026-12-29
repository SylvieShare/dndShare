import assert from 'node:assert/strict'

// This synthetic cast uses an independent session. Validate receipts, not only
// the presence of the chronicle controls. The first hit response is lost.
export async function sequenceSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const base=url+'api/sessions/ritual/'
  const step=base+'events/740/sequence'
  const impact=base+'impacts'
  const read=async()=> (await (await page.request.get(base+'events')).json()).events[0].data.sequence
  const pause=ms=>page.waitForTimeout(ms)
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:70});await pause(620)}
  const reload=async()=>{
    await page.reload()
    await page.waitForSelector('canvas')
    await pause(1970)
  }
  async function send(action,x,y) {
    const endpoint=action==='impact'?impact:step
    const saved=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===endpoint,{timeout:7800})
    await tap(x,y)
    const result=await saved
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    assert.ok(body.clientActionId)
    if(action!=='impact')assert.equal(body.action,action)
    return body
  }
  const start=requests.length
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/ritual?view=events')
  await reload()
  await capture('cast-fresh')
  assert.equal((await read()).revision,0)
  await tap(94,430)
  await capture('cast-select')
  for(const [width,height] of [[320,640],[834,1112],[1440,900],[390,915]]){
    await page.setViewportSize({width,height})
    await capture('cast-select-'+width,650)
  }
  await tap(128,414)
  const target=await send('target',263,618)
  assert.equal(target.target.charUuid,'hero')
  for(const key of ['snapshot','hp','armorClass'])assert.ok(!(key in target.target))
  assert.equal(target.mode,'normal')
  await capture('cast-attack')
  let lost
  await page.route(step,async route=>{
    lost=route.request().postDataJSON()
    const result=await route.fetch()
    assert.ok(result.ok())
    await route.abort('failed')
  },{times:1})
  await tap(140,485)
  await capture('cast-lost')
  await reload()
  await capture('cast-resume')
  assert.equal(lost.action,'hit')
  assert.equal(lost.critical,true)
  const replay=await send('hit',128,198)
  assert.deepEqual(replay,lost)
  assert.equal((await read()).revision,2)
  await capture('cast-choose')
  const chosen=await send('type',156,530)
  assert.equal(chosen.typeId,2)
  await capture('cast-ready')
  await tap(110,513)
  await capture('cast-damage')
  const application=await send('impact',269,525)
  assert.equal(application.sequenceIndex,0)
  assert.equal(application.targets[0].target.charUuid,'hero')
  assert.equal((await read()).hits[0].impacts[0].hpLost,7)
  await capture('cast-applied')
  await send('next',102,541)
  await capture('cast-jump')
  await tap(96,593)
  await capture('cast-retarget')
  await tap(120,484)
  await tap(245,679)
  assert.equal((await read()).revision,4)
  await tap(210,321)
  await tap(108,569)
  const jump=await send('target',263,679)
  assert.equal(jump.target.npcUid,'bat')
  for(const key of ['snapshot','hp','armorClass'])assert.ok(!(key in jump.target))
  assert.equal(jump.mode,'advantage')
  await capture('cast-attack2')
  await send('miss',73,725)
  await capture('cast-miss')
  await send('projectile',130,642)
  await capture('cast-projectile')
  await tap(80,730)
  await capture('cast-closing')
  await send('finish',268,503)
  await reload()
  await capture('cast-closed')
  const history=await read()
  assert.equal(history.finished,true)
  assert.equal(history.revision,8)
  assert.equal(history.projectile,2)
  assert.equal(history.hits[1].status,'miss')
  assert.equal(history.hits[0].impacts.length,1)
  const log=requests.slice(start)
  assert.equal(log.filter(v=>v==='POST /sessions/ritual/events/740/sequence').length,9)
  assert.equal(log.filter(v=>v==='POST /sessions/ritual/impacts').length,1)
}
