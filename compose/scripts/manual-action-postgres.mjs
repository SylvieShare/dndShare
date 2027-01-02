import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,actor,login,shot,tap}=await sessionFixture(origin,hero,'manual-action')
try {
  const owner=await login('owner')
  assert.equal((await owner.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:1',device:'mobile',revision:59,status:'dismissed'}})).status(),204)
  const read=async()=>json(await owner.request.get(actor))
  const actions=doc=>doc.data.values.actions
  const path=origin+'/char/'+hero+'?tab=abilities'
  const first=await read()
  const original=actions(first)[0]
  assert.equal(original.uid,'previous')
  assert.equal(original.description,'<b>Прежнее описание</b>')
  async function open(){
    const loaded=owner.waitForResponse(r=>r.url()===actor && r.ok(),{timeout:18000})
    await owner.goto(path,{waitUntil:'domcontentloaded'})
    await loaded
    await owner.waitForSelector('canvas')
    await owner.waitForTimeout(1400)
  }
  async function commit(){
    const saved=owner.waitForResponse(r=>r.url()===actor+'/data' && r.request().method()==='PATCH' && r.ok(),{timeout:12000})
    await tap(owner,323,884)
    const receipt=await saved
    assert.deepEqual(receipt.request().postDataJSON().patches.map(patch=>[patch.op,patch.path]),
      [['set',['values','actions']]])
    return read()
  }
  async function minutes(value,y=489){
    await tap(owner,84,y)
    await owner.keyboard.press('Control+A')
    await owner.keyboard.press('Backspace')
    await owner.waitForTimeout(140)
    await owner.keyboard.type(value,{delay:75})
  }
  await open()
  await shot(owner,'actions-before')
  await tap(owner,346,247)
  await shot(owner,'manual-editor')
  await tap(owner,100,432)
  await owner.keyboard.insertText('Подготовить ритуал')
  await tap(owner,246,489)
  await tap(owner,137,829)
  await minutes('10')
  await tap(owner,117,788)
  await owner.keyboard.insertText('Свободная рука')
  await owner.keyboard.press('Enter')
  await owner.keyboard.insertText('Компоненты')
  await owner.waitForTimeout(300)
  await shot(owner,'timed-draft')
  for(const width of [834,1440,390]){
    await owner.setViewportSize({width,height:915})
    await owner.waitForTimeout(550)
    await shot(owner,'timed-draft-'+width)
  }
  const created=await commit()
  assert.equal(created.version,first.version+1)
  assert.equal(actions(created).length,2)
  assert.deepEqual(actions(created)[0],original)
  const action=actions(created)[1]
  assert.match(action.uid,/^[0-9a-f-]{36}$/)
  assert.deepEqual(action,{
    uid:action.uid,title:'Подготовить ритуал',description:'',action_type:'timed',
    time:{kind:'minutes',value:10},requirements:['Свободная рука','Компоненты'],
  })

  await waitForSavedSheet(owner,first.userId,hero,created.version,0)
  await owner.goto('about:blank')
  await open()
  await shot(owner,'action-reopened')
  await tap(owner,346,432)
  await shot(owner,'edit-action')
  await minutes('20',432)
  await tap(owner,239,884)
  assert.deepEqual(await read(),created,'Cancelling discards the edited duration')

  await tap(owner,346,432)
  await tap(owner,290,300)
  await tap(owner,137,497)
  const updated=await commit()
  const {time,...otherFields}=action
  assert.equal(updated.version,created.version+1)
  assert.deepEqual(actions(updated),[original,{...otherFields,action_type:'reaction'}])
  await waitForSavedSheet(owner,first.userId,hero,updated.version,0)
  await shot(owner,'reaction-saved')
  assert.deepEqual(errors,[])
  assert.deepEqual(requests.filter(line=>line.includes(' PATCH ')),[
    'owner 200 PATCH /api/char/'+hero+'/data',
    'owner 200 PATCH /api/char/'+hero+'/data',
  ])
  console.log('Verified manual-action duration, requirements, resize, reload, cancellation and type change in PostgreSQL')

} finally {
  await browser.close()
}
