import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'
import {waitForPrimaryAction} from './canvas-actions.mjs'
import {levelNavigation} from './postgres-level.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor}=await sessionFixture(origin,hero,'class-path')
try {
  const page=await login('owner'),endpoint=actor+'/data'
  const read=async()=>json(await page.request.get(actor))
  const initial=await read()
  const {visit,settings}=levelNavigation(page,origin,hero,tap)
  const open=async label=>{
    await visit()
    await settings()
    await tap(page,178,184)
    await page.waitForTimeout(1400)
    await shot(page,label)
  }
  const save=async version=>{
    await waitForPrimaryAction(page,310,880)
    const done=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint,{timeout:10000})
    await tap(page,310,880)
    const result=await done
    assert.ok(result.ok())
    await waitForSavedSheet(page,initial.userId,hero,version,0)
    return (await read()).data.values
  }
  await open('initial')
  await tap(page,310,880)
  assert.deepEqual(await read(),initial)
  await tap(page,300,518)
  await shot(page,'school-menu')
  await tap(page,122,612)
  await shot(page,'school')
  const fifth=await save(initial.version+1)
  const slots=v=>v.spells.slot_pools.long_rest.map(s=>[s.level,s.total,s.used])
  assert.equal(fifth.lvl.level,5)
  assert.equal(fifth.classes[0].subclass.id,61)
  assert.deepEqual(fifth.abilities_class[0],initial.data.values.abilities_class[0])
  assert.deepEqual(fifth.abilities_class.map(a=>a.id),[71,72,73])
  assert.equal(fifth.abilities_class[1].count,3)
  assert.equal(fifth.hp.current,25)
  assert.deepEqual(slots(fifth),[[1,4,1],[2,3,2],[3,2,0]])
  assert.deepEqual(fifth.spells.grants.map(g=>[g.id,g.source.item_id,g.tab_key]),[[91,61,'custom']])
  await open('second')
  await tap(page,260,471)
  await shot(page,'classes')
  await tap(page,130,610)
  await shot(page,'warlock')
  await tap(page,310,880)
  assert.deepEqual((await read()).data.values,fifth,'a subclass from the previous class leaked into the new class')
  await tap(page,310,518)
  await shot(page,'patrons')
  await tap(page,112,617)
  await shot(page,'chosen')
  const marker=requests.length
  for(const [width,height] of [[834,1100],[1440,980],[390,915]]){
    await page.setViewportSize({width,height})
    await page.waitForTimeout(1700)
    await shot(page,'chosen-'+width)
  }
  assert.deepEqual(requests.slice(marker).filter(r=>r.endsWith('/api/account/tutorials')),[],
    'a resize must not start another tutorial over the open form')
  assert.deepEqual((await read()).data.values,fifth,'resizing saved an unconfirmed choice')
  const sixth=await save(initial.version+2)
  assert.deepEqual(sixth.classes.map(c=>[c.id,c.level,c.subclass.id]),[[51,5,61],[52,1,62]])
  assert.equal(sixth.lvl.level,6)
  assert.equal(sixth.lvl.exp,initial.data.values.lvl.exp)
  assert.deepEqual(sixth.abilities_class.slice(0,3),fifth.abilities_class)
  assert.deepEqual(sixth.abilities_class.slice(3).map(a=>[a.id,a.count]),[[74,2]])
  assert.deepEqual(sixth.hp.hitDice.map(d=>[d.die,d.total,d.used]),[['d6',5,2],['d8',1,0]])
  assert.equal(sixth.hp.current,32)
  assert.equal(sixth.hp.temp,2)
  assert.equal(sixth.hp.max.base,39)
  assert.deepEqual(sixth.hp.history.slice(-2).map(h=>[h.classId,h.classLevel,h.gain]),[[51,5,6],[52,1,7]])
  assert.deepEqual(slots(sixth),slots(fifth))
  assert.deepEqual(sixth.spells.slot_pools.short_rest,[{level:1,total:1,used:0}])
  assert.deepEqual(sixth.spells.tabs[0],initial.data.values.spells.tabs[0])
  assert.deepEqual(sixth.spells.tabs.map(t=>[t.key,t.class_item_id,t.casting_ability]),[['custom',51,4],['class:52',52,6]])
  assert.deepEqual(sixth.spells.grants.map(g=>[g.id,g.source.item_id,g.tab_key]),[[91,61,'custom'],[92,62,'class:52']])
  assert.deepEqual(sixth.proficiencies,{'Доспехи':['Лёгкие доспехи'],'Оружие':['Простое оружие']})
  await visit()
  await shot(page,'reopened')
  assert.deepEqual((await read()).data.values,sixth)
  assert.equal(requests.filter(r=>r.endsWith('PATCH /api/char/'+hero+'/data')).length,2)
  // A real visit at tablet width must still offer its uncompleted tour.
  const tutorials=origin+'/api/account/tutorials'
  const desktop=page.waitForResponse(r=>r.url()===tutorials && r.ok(),{timeout:15000})
  await page.setViewportSize({width:834,height:1100})
  await visit()
  await desktop
  await waitForPrimaryAction(page,595,1048)
  await shot(page,'desktop-tour')
  assert.ok(!requests.some(r=>r.includes('PUT /api/account/tutorials')))
  assert.deepEqual(errors,[])
} finally {
  console.log(requests.slice(-12),errors)
  await browser.close()
}
