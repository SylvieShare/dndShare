import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'
import {waitForPrimaryAction} from './canvas-actions.mjs'
import {levelNavigation} from './postgres-level.mjs'

const [origin,hero,mode]=process.argv.slice(2)
assert.ok(['spell','ability'].includes(mode))
const {browser,requests,errors,login,shot,tap,actor}=await sessionFixture(origin,hero,'replace-'+mode)
try {
  const page=await login('owner'),endpoint=actor+'/data'
  const read=async()=>json(await page.request.get(actor))
  const initial=await read()
  const {visit,settings}=levelNavigation(page,origin,hero,tap)
  await visit()
  await settings()
  await tap(page,178,184)
  await page.waitForTimeout(1400)
  await shot(page,'initial')
  if(mode==='spell'){
    await tap(page,310,812)
    await tap(page,304,812)
    await shot(page,'choices')
    await tap(page,120,754)
  }else{
    await tap(page,132,659)
    await shot(page,'choices')
    await tap(page,115,810)
  }
  await shot(page,'selected')
  assert.deepEqual(await read(),initial)
  await waitForPrimaryAction(page,310,881)
  const sent=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint,{timeout:10000})
  await tap(page,310,881)
  assert.ok((await sent).ok())
  await waitForSavedSheet(page,initial.userId,hero,initial.version+1,0)
  const v=(await read()).data.values
  const original=initial.data.values
  assert.deepEqual(v.spells.grants[0],original.spells.grants[0])
  assert.equal(v.spells.grants.length,2)
  const grant=v.spells.grants[1]
  if(mode==='spell'){
    const spells=v.spells.tabs[1].spells
    assert.deepEqual(spells.map(row=>row.id),[53,9712])
    assert.deepEqual(spells[0],original.spells.tabs[1].spells[0])
    assert.ok(spells[1].key && spells[1].key!=='spark')
    assert.deepEqual([grant.id,grant.source.item_id,grant.tab_key],[9713,51,'bard'])
    assert.deepEqual(v.spells.slot_pools.long_rest.slice(5),[{level:3,total:2,used:0}])
  }else{
    assert.deepEqual(v.feature_choices,{'8110':['other']})
    assert.deepEqual(v.states,original.states.slice(2))
    assert.deepEqual(v.abilities_story,original.abilities_story)
    assert.equal(v.abilities_story[0].count,2)
    assert.deepEqual(v.abilities_class.map(a=>a.id),[810,812])
    const added=v.abilities_class[1]
    assert.equal(added.count,3)
    assert.ok(added.uid && added.uid!=='original-rune')
    assert.deepEqual(v.spells.tabs,original.spells.tabs)
    assert.deepEqual([grant.id,grant.source.item_id],[96,812])
  }
  assert.equal(v.lvl.level,5)
  assert.equal(v.spells.tabs[0],null)
  assert.equal(v.spells.tabs[2],'archive')
  assert.deepEqual(v.spells.tabs[3],initial.data.values.spells.tabs[3])
  assert.deepEqual(v.spells.slot_pools.long_rest.slice(0,5),initial.data.values.spells.slot_pools.long_rest)
  await visit()
  assert.deepEqual((await read()).data.values,v)
  assert.equal(requests.filter(r=>r.endsWith('PATCH /api/char/'+hero+'/data')).length,1)
  assert.deepEqual(errors,[])
} finally {
  console.log(requests.slice(-12),errors)
  await browser.close()
}
