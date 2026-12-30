import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'
import {waitForCanvasLabel,waitForPrimaryAction} from './canvas-actions.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor}=await sessionFixture(origin,hero,'progression')
try {
  const page=await login('owner'),endpoint=actor+'/data'
  const read=async()=>json(await page.request.get(actor))
  const initial=await read()
  const stored=async()=> (await waitForSavedSheet(page,initial.userId,hero,initial.version+4,0,{includeRaw:true})).raw
  const visit=async()=>{
    await page.goto(origin+'/char/'+hero,{waitUntil:'domcontentloaded'})
    await page.waitForSelector('canvas')
    await page.waitForSelector('#dnd-loading',{state:'detached'})
    await page.waitForTimeout(2100)
  }
  const settings=async()=>{
    await waitForCanvasLabel(page,{x:168,y:36,width:63,height:25},40)
    await tap(page,356,38)
    await waitForCanvasLabel(page,{x:121,y:309,width:116,height:16})
  }
  await visit()
  await settings()
  await shot(page,'menu')
  await tap(page,178,184)
  await page.waitForTimeout(1400)
  await shot(page,'level')
  await waitForPrimaryAction(page,310,880)
  const other=await login('owner')
  const packets=[]
  let competing=null
  const lost=page.waitForEvent('requestfailed',{predicate:r=>r.url()===endpoint && r.method()==='PATCH',timeout:12000})
  await page.route(endpoint,async route=>{
    if(route.request().method()!=='PATCH')return route.continue()
    packets.push(route.request().postDataJSON())
    if(competing){
      const command=competing
      competing=null
      const result=await json(await other.request.patch(endpoint,{data:command}))
      assert.equal(result.version,command.baseVersion+1)
    }
    const response=await route.fetch()
    if(packets.length===1 && response.ok())return route.abort('failed')
    return route.fulfill({response})
  })
  await tap(page,310,880)
  await lost
  const advanced=await read()
  assert.equal(advanced.version,initial.version+1)
  const v=advanced.data.values
  assert.equal(v.lvl.level,5)
  assert.equal(v.lvl.exp,initial.data.values.lvl.exp)
  assert.equal(v.classes[0].level,5)
  assert.equal(v.hp.max.base,36)
  assert.equal(v.hp.current,44)
  assert.equal(v.hp.temp,2)
  assert.deepEqual(v.hp.history.map(r=>[r.kind,r.gain]),[['untracked',29],['level',7]])
  assert.deepEqual(v.hp.hitDice,[{die:'d8',total:5,used:2}])
  assert.deepEqual(v.abilities_class.map(a=>[a.id,a.count]),[[56,3]])
  assert.deepEqual(v.spells.grants.map(g=>[g.id,g.source.item_id,g.tab_key]),[[57,51,'bard']])
  assert.deepEqual(v.spells.slot_pools.long_rest.map(s=>[s.level,s.total,s.used]),[[1,4,1],[2,3,2],[3,2,0]])
  await visit()
  await waitForSavedSheet(page,initial.userId,hero,advanced.version,0)
  assert.deepEqual(await read(),advanced)
  assert.equal(packets.length,2)
  assert.deepEqual(packets[1],packets[0])
  assert.equal(packets[0].baseVersion,initial.version)
  await shot(page,'saved')
  const history=async(label,y,version)=>{
    await settings()
    await tap(page,173,317)
    await shot(page,label+'-menu')
    const saved=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint&&r.ok(),{timeout:10000})
    await tap(page,188,y)
    assert.ok((await saved).ok())
    await waitForSavedSheet(page,initial.userId,hero,version,0)
    await shot(page,label)
    return (await read()).data
  }
  assert.deepEqual(await history('undo',409,initial.version+2),initial.data)
  await visit()
  // A second device saves a note while the redo is on the wire. Retrying
  // the level change must preserve that unrelated edit.
  competing={baseVersion:initial.version+2,mutationId:randomUUID(),
    patches:[{op:'set',path:['values','notes'],value:'Письмо из порта'}]}
  const expected=structuredClone(advanced.data)
  expected.values.notes='Письмо из порта'
  assert.deepEqual(await history('redo',450,initial.version+4),expected)
  const before=await stored()
  await visit()
  const after=await stored()
  assert.ok(after && after===before,'refresh replaced the byte representation of an unchanged sheet')
  await shot(page,'reopened')
  assert.deepEqual((await read()).data,expected)
  assert.equal(packets.length,5)
  assert.deepEqual(packets.map(p=>p.baseVersion),[0,0,1,2,3].map(offset=>initial.version+offset))
  assert.deepEqual(packets[3].patches,packets[4].patches)
  // Damage intersects the next undo. The whole undo must stay local.
  competing={baseVersion:initial.version+4,mutationId:randomUUID(),
    patches:[{op:'set',path:['values','hp','current'],value:39}]}
  await settings()
  await tap(page,173,317)
  await shot(page,'last-undo')
  const rejected=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint&&r.status()===409,{timeout:10000})
  await tap(page,188,409)
  await page.waitForTimeout(900)
  await shot(page,'after-undo')
  await rejected
  await page.waitForTimeout(1000)
  await visit()
  await shot(page,'conflict')
  const blocked=await waitForSavedSheet(page,initial.userId,hero,initial.version+4,1)
  assert.ok(blocked.draft.blocked)
  assert.ok(blocked.queue.includes(hero))
  expected.values.hp.current=39
  assert.deepEqual((await read()).data,expected)
  await tap(page,243,220)
  await shot(page,'accept')
  await waitForPrimaryAction(page,277,496)
  await tap(page,277,496)
  await waitForSavedSheet(page,initial.userId,hero,initial.version+5,0)
  await visit()
  await shot(page,'resolved')
  assert.deepEqual((await read()).data,expected)
  assert.equal(packets.length,6)
  assert.deepEqual(errors,Array(2).fill('owner 409 /api/char/'+hero+'/data'))
} finally {
  console.log(requests.slice(-12),errors)
  await browser.close()
}
