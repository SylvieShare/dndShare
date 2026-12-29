import assert from 'node:assert/strict'
import {profileRecords} from './profile-boundary-smoke.mjs'
import {randomUUID} from 'node:crypto'
import {sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,sessions,login,shot,tap}=await sessionFixture(origin,hero,'chat')
const mail=id=>origin+'/api/char/'+id+'/interactions'
async function json(response,status=200){
  assert.equal(response.status(),status,response.ok()?undefined:await response.text())
  return response.json()
}
try{
  const master=await login('guest')
  const {uuid}=await json(await master.request.post(sessions,{data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid
  async function join(name){
    const page=await login(name)
    const {chars}=await json(await page.request.get(origin+'/api/chars'))
    const [character]=chars
    const response=await page.request.post(room+'/join',{data:{charId:character.id,replaceExisting:false}})
    assert.equal(response.status(),204)
    return {page,id:character.uuid}
  }
  const owner=await join('owner'),peer=await join('peer'),observer=await join('observer')
  assert.equal(owner.id,hero)
  const inbox=id=>mail(id)+'?sessionUuid='+uuid
  const history=(a,b)=>inbox(a)+'&peer='+b
  async function open({page,id}){
    const connected=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await page.goto(origin+'/char/'+id,{waitUntil:'domcontentloaded'})
    await connected
    await page.waitForTimeout(1700)
  }
  await Promise.all([open(owner),open(peer)])
  // Wait for the application's own live refresh, without polling from the test.
  const delivery=({page,id})=>page.waitForResponse(async r=>{
    if(!r.url().startsWith(inbox(id))||!r.ok())return false
    const {events}=await r.json()
    return events.some(e=>e.type==='chat_message'&&e.data.recipientCharUuid===id)
  },{timeout:10000})
  const incoming=delivery(owner)
  const first='Встречаемся у маяка'
  const {event}=await json(await peer.page.request.post(mail(peer.id),{data:{sessionUuid:uuid,
    recipientCharUuid:hero,clientActionId:randomUUID(),type:'chat_message',message:first}}),201)
  const received=await json(await incoming)
  assert.deepEqual(received.events.map(e=>e.id),[event.id])
  await owner.page.waitForTimeout(900)
  await shot(owner.page,'received')
  await tap(owner.page,302,41)
  await shot(owner.page,'inbox')
  await tap(owner.page,115,183)
  await shot(owner.page,'thread')
  const receipt=owner.page.waitForResponse(r=>r.url()===mail(hero)+'/read',{timeout:5000})
  await tap(owner.page,90,664)
  assert.deepEqual((await receipt).request().postDataJSON(),{sessionUuid:uuid,peerUuid:peer.id,throughId:event.id})
  assert.deepEqual((await json(await owner.page.request.get(inbox(hero)))).events,[])
  await shot(owner.page,'read')
  await tap(owner.page,125,740)
  await owner.page.keyboard.insertText('В полночь')
  await owner.page.waitForTimeout(450)
  await shot(owner.page,'draft')
  assert.equal(event.data.message,first)
  const reply=delivery(peer)
  const queued=async()=> (await profileRecords(owner.page)).keys.some(key=>key.endsWith(':exchange:'+uuid+':'+hero))
  const lost=owner.page.waitForEvent('requestfailed',{predicate:r=>r.url()===mail(hero)&&r.method()==='POST',timeout:8500})
  let original,ack,wasPending
  // Persist the real command and lose only its HTTP response.
  await owner.page.route(mail(hero),async route=>{
    original=route.request().postDataJSON()
    wasPending=await queued()
    ack=await json(await route.fetch(),201)
    await route.abort('failed')
  },{times:1})
  await tap(owner.page,65,812)
  const [delivered]=await Promise.all([reply,lost])
  const pending=await json(delivered)
  assert.deepEqual(pending.events.map(e=>e.data.message),['В полночь'])
  assert.equal(wasPending,true)
  assert.equal(original.recipientCharUuid,peer.id)
  assert.equal(ack.event.clientActionId,original.clientActionId)
  for(let n=0;n<40 && await queued();n++)await owner.page.waitForTimeout(150)
  assert.equal(await queued(),false,'History must clear the pending message without a second click')
  await owner.page.waitForTimeout(700)
  await shot(owner.page,'sent')
  await shot(peer.page,'reply')
  assert.ok(!requests.some(r=>r.endsWith(' POST /api/char/'+hero+'/interactions')))
  // Explicit API replay proves idempotence independently of recovery in the UI.
  const replay=await json(await owner.page.request.post(mail(hero),{data:original}),201)
  assert.equal(replay.event.id,ack.event.id)
  for(const [a,b] of [[owner,peer],[peer,owner]]){
    const {events}=await json(await a.page.request.get(history(a.id,b.id)))
    assert.deepEqual(events.map(e=>e.id),[ack.event.id,event.id])
  }
  const logs=doc=>doc.events.filter(e=>e.type==='chat_message')
  assert.deepEqual(logs(await json(await master.request.get(room+'/events'))).map(e=>e.data.message),[first,'В полночь'])
  const outsider=await json(await observer.page.request.get(room+'/events'))
  assert.deepEqual(logs(outsider),[])
  for(const text of [first,'В полночь'])assert.ok(!JSON.stringify(outsider).includes(text))
  assert.deepEqual((await json(await observer.page.request.get(inbox(observer.id)))).events,[])
  assert.equal((await observer.page.request.get(history(hero,peer.id))).status(),403)
  assert.deepEqual(errors,[])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
