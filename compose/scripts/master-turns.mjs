import assert from 'node:assert/strict'
import path from 'node:path'

export async function masterTurns({page,player,url,output,room,base,original,shot,tap}){
  const screen=await page.context().browser().newContext({viewport:{width:1080,height:680},locale:'ru-RU'})
  const viewer=await screen.newPage()
  const failures=[]
  viewer.on('pageerror',err=>failures.push(err.message))
  const view=name=>viewer.screenshot({path:path.join(output,'turns-'+name+'.png')})
  const owner=name=>player.screenshot({path:path.join(output,'turns-owner-'+name+'.png')})
  const endpoint=url+'api/public/sessions/SHOW/encounter'
  const next=()=>viewer.waitForResponse(r=>r.url()===endpoint&&r.ok(),{timeout:15000})
  try{
    const ready=next()
    await Promise.all([viewer.goto(url+'#/screen/SHOW'),page.goto(url+'#/sessions/table?view=combat'),
      player.goto(url+'#/char/hero?tab=combat')])
    const first=await (await ready).json()
    assert.equal(first.currentUid,'p-27')
    assert.equal(first.combatants[0].states[0].code,'red:prone')
    await page.waitForTimeout(2100)
    await shot('turns')
    await view('first')
    await owner('first')
    async function advance(uid,round) {
      const [write]=await Promise.all([
        page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===room+'/encounter',{timeout:9000}),
        tap(page,162,275)
      ])
      assert.ok(write.ok())
      const snapshot=await (await next()).json()
      assert.equal(snapshot.currentUid,uid)
      assert.equal(snapshot.round,round)
      await viewer.waitForTimeout(900)
      return snapshot
    }
    const second=await advance('wolf',2)
    assert.deepEqual(second.combatants,first.combatants)
    assert.deepEqual((await (await player.request.get(base)).json()).data,original.data)
    await view('second')
    await player.mouse.move(170,710)
    await player.mouse.wheel(0,875)
    await player.waitForTimeout(900)
    await owner('conditions')
    const badge={x:20,y:535,width:140,height:38}
    const marked=await page.screenshot({clip:badge})
    const queue={x:17,y:56,width:116,height:116}
    const withIcon=await viewer.screenshot({clip:queue})
    await tap(player,325,582)
    const [response]=await Promise.all([
      player.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===base+'/data',{timeout:9000}),
      tap(player,325,582),
    ])
    assert.ok(response.ok())
    const updated=await (await player.request.get(base)).json()
    assert.equal(updated.version,original.version+1)
    assert.deepEqual(updated.data.values.health,{current:18,conditions:[],injuries:[]})
    const cleared=await (await next()).json()
    assert.equal(cleared.currentUid,'wolf')
    assert.deepEqual(cleared.combatants[0].states,[])
    await viewer.waitForTimeout(1000)
    await shot('turns-cleared')
    await view('cleared')
    assert.ok(!marked.equals(await page.screenshot({clip:badge})),'GM still sees the condition')
    assert.ok(!withIcon.equals(await viewer.screenshot({clip:queue})),'The public badge was not removed')
    const third=await advance('p-27',3)
    assert.deepEqual(third.combatants,cleared.combatants)
    await view('round-three')
    assert.equal((await (await player.request.get(base)).json()).version,updated.version)
    console.log('GM and public display followed two turns and the player removed the condition once')
    assert.deepEqual(failures,[])
  }finally{await screen.close()}
}
