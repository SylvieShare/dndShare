import assert from 'node:assert/strict'

// RED is a tabletop character document. Only gameplay state and dice are sent to the loopback fixture.
export async function roomsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/char/skye'
  const start=requests.length
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url+'#/char/skye')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y){
    await page.mouse.click(x,y,{delay:58})
    await page.waitForTimeout(480)
  }
  async function command(x,y,roll=false){
    const done=page.waitForResponse(r=>r.request().method()===(roll?'POST':'PATCH')&&
      r.url()===endpoint+(roll?'/red-roll':'/data'),{timeout:8500})
    await tap(x,y)
    const result=await done
    assert.ok(result.ok())
    const body=result.request().postDataJSON()
    await page.waitForTimeout(550)
    if(roll) {
      assert.ok(body.actionId)
      assert.equal(body.kind,'interface')
      return body
    }
    assert.ok(body.mutationId)
    assert.equal(body.patches.length,1)
    assert.deepEqual(body.patches[0].path,['values','netrunning'])
    return body.patches[0].value
  }
  await tap(790,104)
  const linked=await command(300,354)
  assert.equal(linked.connected,true)
  assert.equal(linked.actionsRemaining,2)
  await tap(296,876)
  await capture('red-node-check')
  const gate=await command(908,605,true)
  assert.equal(gate.targetNodeUid,'entry')
  assert.equal(gate.dv,8)
  await tap(937,582)
  await page.mouse.move(823,751)
  await page.mouse.wheel(0,2180)
  await capture('red-rooms')
  const step=await command(1361,360)
  assert.equal(step.nodeUid,'archive')
  assert.equal(step.nodes[0].unlocked,true)
  assert.equal(step.actionsRemaining,1)
  const use=await command(367,864)
  assert.equal(use.actionsRemaining,0)
  assert.equal(use.virus.spent,1)
  await capture('red-project')
  await tap(327,927)
  const final=await command(902,605,true)
  assert.equal(final.mode,'virus')
  assert.equal(final.dv,10)
  await capture('red-project-complete')
  const sheet=await (await page.request.get(endpoint)).json()
  assert.equal(sheet.data.values.netrunning.virus.spent,0)
  assert.equal(requests.slice(start).filter(r=>r==='POST /char/skye/red-roll').length,2)
  await page.setViewportSize({width:390,height:915})
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1650)
  await tap(265,108)
  await capture('red-rooms-phone')
}
