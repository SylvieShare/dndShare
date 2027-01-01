import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero,edition]=process.argv.slice(2)
const {browser,requests,errors,actor,sessions,login,shot,tap}=await sessionFixture(origin,hero,'dnd-conditions-'+edition)
try {
  assert.ok(['2014','2024'].includes(edition))
  const version=edition==='2024'?4:1
  const master=await login('guest'),owner=await login('owner')
  const {uuid}=await json(await master.request.post(sessions,{data:{name:'Маяк',systemId:1,sourceVersionId:version}}))
  const room=sessions+'/'+uuid
  const {chars}=await json(await owner.request.get(origin+'/api/chars'))
  assert.equal((await owner.request.post(room+'/join',{data:{charId:chars[0].id}})).status(),204)
  for(const [page,flow,key] of [[owner,'character','edition:'+version],[master,'session-dm','source:1']]) {
    assert.equal((await page.request.put(origin+'/api/account/tutorials',{data:{
      flowId:flow,sourceKey:key,device:'mobile',revision:59,status:'dismissed'}})).status(),204)
  }
  async function visit(page,path) {
    const live=page.waitForResponse(r=>r.url().startsWith(room+'/live') && r.ok(),{timeout:22000})
    await page.goto(origin+path,{waitUntil:'domcontentloaded'})
    await live
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1400)
  }
  await Promise.all([visit(owner,'/char/'+hero),visit(master,'/sessions/'+uuid+'?view=combat')])
  const saved=async()=>json(await owner.request.get(actor))
  const {participants}=await json(await master.request.get(room))
  assert.equal(participants.find(row=>row.charUuid===hero)?.sourceVersion,edition)
  const {targets}=await json(await master.request.get(room+'/save-targets'))
  assert.equal(targets.find(row=>row.charUuid===hero)?.snapshot?.rulesVersion,edition)
  const seed=await saved()
  assert.equal(seed.sourceVersion,edition)
  assert.equal(seed.data.values.inspiration,'1')
  await tap(master,112,32)
  await shot(master,'party-before')
  await shot(owner,'sheet-before')
  await tap(owner,357,123)
  await shot(owner,'sheet-statuses')
  await tap(owner,220,886)
  await shot(owner,'inspiration-editor')
  const opened=master.waitForResponse(r=>r.url()===actor && r.ok(),{timeout:12000})
  await tap(master,87,830)
  await opened
  await master.waitForTimeout(750)
  await shot(master,'exhaustion-editor')
  const endpoint=actor+'/data'
  const edits=response=>response.request().postDataJSON().patches.map(({op,path,value})=>({op,path,value}))
  const speed=()=>owner.screenshot({clip:{x:68,y:87,width:58,height:39}})
  const oldSpeed=await speed()
  const changed=owner.waitForResponse(async r=>r.url()===actor && r.ok() &&
    (await r.json().catch(()=>({}))).data?.values?.exhaustion?.level===3,{timeout:16000})
  const masterSave=master.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH' && r.ok(),{timeout:14000})
  const workspace=master.url()
  await tap(master,342,529)
  await tap(master,320,883)
  const masterReceipt=await masterSave
  await changed
  assert.equal(master.url(),workspace)
  const expected={...seed.data.values.exhaustion,level:3}
  assert.deepEqual(edits(masterReceipt),[{op:'set',path:['values','exhaustion'],value:expected}])
  await owner.waitForTimeout(800)
  assert.equal(oldSpeed.equals(await speed()),edition==='2014','Speed readout disagrees with the edition')
  await shot(owner,'sheet-after-master')
  await shot(master,'party-after-master')

  const spend=owner.waitForResponse(r=>r.url()===endpoint && r.request().method()==='PATCH' && r.ok(),{timeout:14000})
  await tap(owner,345,765)
  await tap(owner,322,884)
  const spent=await spend
  assert.deepEqual(edits(spent),[{op:'set',path:['values','inspiration'],value:false}])
  await owner.waitForTimeout(750)
  await shot(owner,'sheet-spent')
  await shot(master,'party-spent')
  const after=await saved()
  assert.deepEqual(after.data.values.exhaustion,expected)
  assert.equal(after.data.values.inspiration,false)
  assert.equal(after.version,seed.version+2)

  for(const width of [834,1440]) {
    await master.setViewportSize({width,height:915})
    await master.waitForTimeout(500)
    await shot(master,'party-'+width)
  }
  assert.deepEqual(errors,[])
  assert.deepEqual(requests.filter(r=>r.includes(' PATCH ')),[
    'guest 200 PATCH /api/char/'+hero+'/data',
    'owner 200 PATCH /api/char/'+hero+'/data',
  ])
  console.log(edition,'verified scoped status edit, live speed and tracked inspiration')
} finally {
  await browser.close()
}
