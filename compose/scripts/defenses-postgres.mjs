import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,sessions,login,shot,tap}=await sessionFixture(origin,hero,'defenses')
try {
  const gm=await login('guest'),player=await login('owner')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid
  const {chars}=await json(await player.request.get(origin+'/api/chars'))
  const charId=chars.find(c=>c.uuid===hero).id
  assert.equal((await player.request.post(room+'/join',{data:{charId,replaceExisting:false}})).status(),204)
  async function visit(tab,flow){
    const tutorial=await tab.request.put(origin+'/api/account/tutorials',{data:{
      flowId:flow,sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
    assert.equal(tutorial.status(),204)
    const ready=tab.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:22000})
    await tab.goto(origin+'/sessions/'+uuid+'?view=combat',{waitUntil:'domcontentloaded'})
    await ready
    await tab.waitForSelector('canvas')
    await tab.waitForTimeout(2000)
  }
  await visit(gm,'session-dm')
  await tap(gm,112,32)
  await gm.waitForTimeout(1000)
  await shot(gm,'party')
  await visit(player,'session-player')
  await shot(player,'player')
  const roster=tab=>tab.screenshot({clip:{x:16,y:177,width:358,height:708}})
  const metric=(x,width)=>gm.screenshot({clip:{x,y:755,width,height:40}})
  const armor=await metric(221,37),perception=await metric(262,47),investigation=await metric(312,47)
  const oldGm=await roster(gm),oldPlayer=await roster(player)
  const member=async()=> (await json(await gm.request.get(room))).participants.find(row=>row.charUuid===hero)
  const before=await member()
  assert.equal(before.canOpenSheet,true)
  const edit=await json(await player.request.patch(actor+'/data',{data:{
    baseVersion:before.version,mutationId:randomUUID(),
    patches:[{op:'set',path:['values','DEX','value'],value:18},{op:'set',path:['values','WIS','value'],value:12}],
    metadata:[{}],
  }}))
  assert.equal(edit.version,before.version+1)
  for(let n=0;n<45&&oldGm.equals(await roster(gm));n++)await gm.waitForTimeout(200)
  await gm.waitForTimeout(1000)
  assert.ok(!oldGm.equals(await roster(gm)),'the GM readout must react to the live change')
  assert.ok(oldPlayer.equals(await roster(player)),'the player must not receive the GM readout')
  assert.ok(!armor.equals(await metric(221,37)),'Dexterity changed the armor score')
  assert.ok(!perception.equals(await metric(262,47)),'Wisdom changed passive perception')
  assert.ok(investigation.equals(await metric(312,47)),'investigation should not change')
  await shot(gm,'updated')
  const summary=await roster(gm)
  await tap(gm,290,775)
  assert.ok(!summary.equals(await roster(gm)),'expected a read-only breakdown')
  await shot(gm,'details')
  await tap(gm,6,180)
  await gm.setViewportSize({width:834,height:915})
  await gm.waitForTimeout(1000)
  await shot(gm,'tablet')
  await shot(player,'player-updated')
  assert.equal((await member()).version,edit.version)
  assert.ok(!requests.some(r=>r.includes('/api/char/'+hero)), 'session indicators must not fetch a private sheet')
  const privateKeys=async()=> (await profileRecords(gm)).keys.filter(k=>
    k.endsWith(':sheet:'+hero)||k.endsWith(':sheet-library:'+hero))
  assert.deepEqual(await privateKeys(),[])
  await player.close()
  await gm.setViewportSize({width:390,height:915})
  await gm.waitForTimeout(1000)
  const details=()=>gm.screenshot({clip:{x:60,y:425,width:280,height:190}})
  const closed=await details()
  await tap(gm,290,775)
  assert.ok(!closed.equals(await details()))
  const removed=await gm.request.delete(room+'/participants/'+charId)
  assert.ok(removed.ok())
  for(let n=0;n<45&&!closed.equals(await details());n++)await gm.waitForTimeout(200)
  await shot(gm,'removed')
  assert.ok(closed.equals(await details()),'the open breakdown must close on removal')
  assert.deepEqual((await json(await gm.request.get(room))).participants,[])
  assert.equal((await gm.request.get(actor)).status(),401)
  assert.deepEqual(await privateKeys(),[])
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
