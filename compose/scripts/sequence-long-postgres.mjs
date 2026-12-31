import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap}=await sessionFixture(origin,hero,'sequence-long')
try{
  const owner=await login('owner'),peer=await login('peer')
  const uuid='71000000-0000-4000-8000-000000000001'
  const room=origin+'/api/sessions/'+uuid
  const guide=await owner.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-player',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  async function visit(page,path,name){
    const connected=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await page.goto(origin+path)
    await connected
    await page.waitForTimeout(1700)
    await shot(page,name)
  }
  const sheet='/char/'+hero+'?session='+uuid
  const badge=()=>owner.screenshot({clip:{x:299,y:21,width:24,height:22}})
  const regular=await json(await owner.request.get(room+'/events?limit=100'))
  assert.equal(regular.events.length,100)
  assert.ok(!regular.events.some(e=>e.action==='Давние лучи'))
  await visit(owner,sheet,'pending')
  const waiting=await badge()
  await tap(owner,143,847)
  await owner.waitForTimeout(1500)
  await shot(owner,'choice')
  const id=owner.url().match(/&event=([0-9]+)$/)?.[1]
  assert.ok(id&&Number(id)>0)
  const step=room+'/events/'+id+'/sequence'
  const forbidden=await peer.request.post(step,{data:{action:'type',revision:2,typeId:501,clientActionId:'12340000-0000-4000-8000-000000000001'}})
  assert.equal(forbidden.status(),404)
  const [picked]=await Promise.all([
    owner.waitForResponse(r=>r.url()===step&&r.request().method()==='POST',{timeout:8500}),
    tap(owner,78,861),
  ])
  const result=await json(picked)
  assert.equal(result.event.action,'Давние лучи')
  assert.equal(result.event.data.sequence.hits[0].damageType.id,501)
  assert.ok(!JSON.stringify(result).includes('Секрет мастера'))
  await owner.waitForTimeout(1000)
  await shot(owner,'resolved')
  await visit(owner,sheet,'after')
  assert.ok(!waiting.equals(await badge()))
  assert.equal(requests.filter(r=>r.endsWith(' POST /api/sessions/'+uuid+'/events/'+id+'/sequence')).length,1)
  assert.deepEqual(errors,[])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
