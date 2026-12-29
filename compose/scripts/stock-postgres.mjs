import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,sessions,login,actor,shot,tap}=await sessionFixture(origin,hero,'stock')
try{
  const master=await login('guest'),owner=await login('owner')
  const guide=await master.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  const {uuid}=await json(await master.request.post(sessions,{data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid,inventory=room+'/inventory'
  const {chars}=await json(await owner.request.get(origin+'/api/chars'))
  assert.equal((await owner.request.post(room+'/join',{data:{charId:chars[0].id,replaceExisting:false}})).status(),204)
  assert.equal((await owner.request.get(inventory)).status(),403)
  assert.equal((await owner.request.post(inventory,{data:{source:'items',name:'Чужая запись',
    clientActionId:randomUUID(),entry:{count:1}}})).status(),403)
  const contents=()=>master.request.get(inventory).then(r=>json(r))
  const add=async name=>json(await master.request.post(inventory,{data:{
    source:'items',name,clientActionId:randomUUID(),entry:{count:1,override:{name}}}}))
  const open=async(page,path)=>{
    const live=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await page.goto(origin+path,{waitUntil:'domcontentloaded'})
    await live
    await page.waitForTimeout(2100)
  }
  await Promise.all([open(master,'/sessions/'+uuid),open(owner,'/char/'+hero)])
  await shot(master,'table')
  await tap(master,175,88)
  await shot(master,'empty')
  await tap(master,80,275)
  await tap(master,161,350)
  await shot(master,'create')
  await tap(master,94,525)
  await master.keyboard.insertText('Карта маяка')
  await tap(master,341,578)
  await tap(master,112,762)
  await master.keyboard.insertText('Северный вход')
  await tap(master,327,884)
  await shot(master,'saved')
  const [map]=(await contents()).entries
  assert.ok(map?.id,'Missing custom stock entry')
  assert.equal(map.entry.count,2)
  assert.ok(map.entry.override.desc.includes('Северный вход'))
  await add('Ключ')
  await master.waitForTimeout(1400)
  await shot(master,'after-live')
  await tap(master,53,264)
  await tap(master,154,416)
  await tap(master,150,294)
  await shot(master,'swapped')
  const [key,moved]=(await contents()).entries
  assert.equal(moved.id,map.id)
  assert.equal(moved.slot,1)
  assert.equal(key.slot,0)
  await tap(master,150,264)
  await shot(master,'menu')
  await tap(master,151,372)
  await shot(master,'recipients')
  // A stale move must leave both the old and new occupants unchanged.
  const stale=await master.request.post(inventory+'/'+map.id+'/move',{data:{fromSlot:0,slot:2,targetEntryId:null}})
  assert.equal(stale.status(),409)
  assert.deepEqual((await contents()).entries,[key,moved])
  await tap(master,95,467)
  await shot(master,'outgoing')
  const sent=await contents()
  assert.deepEqual(sent.entries,[key])
  const [offer]=sent.transfers
  assert.equal(offer.recipientCharUuid,hero)
  assert.equal(offer.entry.count,2)
  await tap(owner,302,41)
  await tap(owner,125,190)
  await shot(owner,'decision')
  await tap(owner,118,323)
  await owner.waitForTimeout(650)
  await shot(master,'accepted')
  const sheet=()=>owner.request.get(actor).then(r=>json(r))
  const received=await sheet()
  const stack=received.data.values.items.sections[0].items[0]
  assert.equal(stack.uid,'transfer-'+offer.id)
  assert.equal(stack.count,2)
  assert.equal(stack.override.desc,map.entry.override.desc)
  async function giveBack(){
    const doc=await sheet()
    const back=await json(await owner.request.post(actor+'/item-transfers',{data:{
      sessionUuid:uuid,recipientCharUuid:'dm',version:doc.version,entryUid:stack.uid,
      purpose:'transfer',source:'items',clientActionId:randomUUID()}}))
    assert.equal(back.transfer.addressedToDm,true)
    await master.waitForTimeout(1400)
    return back.transfer
  }
  async function decide(transfer,x,result){
    const endpoint=room+'/events/'+transfer.eventId+'/'+(result==='accepted'?'approve':'application')
    const done=master.waitForResponse(r=>r.request().method()==='POST'&&r.url()===endpoint,{timeout:8000})
    await tap(master,x,642)
    const receipt=await json(await done)
    assert.equal(receipt.transfer.status,result)
    assert.deepEqual((await contents()).transfers,[])
    await master.waitForTimeout(650)
  }
  const rejected=await giveBack()
  await shot(master,'incoming')
  await decide(rejected,181,'rejected')
  assert.deepEqual((await sheet()).data.values.items.sections[0].items,[stack])
  const accepted=await giveBack()
  await decide(accepted,74,'accepted')
  await shot(master,'returned')
  const returned=(await contents()).entries
  assert.equal(returned.length,2)
  assert.equal(returned[1].entry.count,2)
  assert.equal(returned[1].entry.override.desc,map.entry.override.desc)
  assert.deepEqual((await sheet()).data.values.items.sections[0].items,[])
  await tap(master,150,264)
  await tap(master,151,372)
  await tap(master,95,467)
  const [recall]=(await contents()).transfers
  await decide(recall,73,'rejected')
  await shot(master,'recalled')
  const final=await contents()
  assert.equal(final.entries.length,2)
  assert.deepEqual(final.entries.map(e=>e.name),['Ключ','Карта маяка'])
  assert.deepEqual((await sheet()).data.values.items.sections[0].items,[])
  assert.deepEqual(errors,[])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
