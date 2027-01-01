import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'
import {waitForCanvasLabel} from './canvas-actions.mjs'

const [origin,hero,scenario]=process.argv.slice(2)
const {browser,requests,errors,sessions,login,actor,shot,tap}=await sessionFixture(origin,hero,scenario==='catalogue'?'stock-catalogue':'stock')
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
  const run=scenario==='catalogue'?catalogueWeapon:exchange
  await run({master,owner,uuid,room,inventory,contents,add,open})
  assert.deepEqual(errors,[])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}

async function exchange({master,owner,uuid,room,inventory,contents,add,open}){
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
  async function inspectTransfer(page, y, label) {
    const address = page.url()
    const before = await contents()
    const writes = requests.filter(row => / (POST|PATCH|DELETE) /.test(row)).length
    await tap(page,137,y)
    await waitForCanvasLabel(page,{x:18,y:788,width:130,height:29})
    await shot(page,label)
    assert.equal(page.url(),address,'Opening a description keeps the current route')
    await tap(page,334,884)
    assert.equal(page.url(),address)
    assert.deepEqual(await contents(),before,'Inspecting an offer must preserve the transfer')
    assert.equal(requests.filter(row => / (POST|PATCH|DELETE) /.test(row)).length,writes)
  }
  await inspectTransfer(owner,291,'player-transfer-description')
  await tap(owner,118,343)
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
    await tap(master,x,601)
    const receipt=await json(await done)
    assert.equal(receipt.transfer.status,result)
    assert.deepEqual((await contents()).transfers,[])
    await master.waitForTimeout(650)
  }
  const rejected=await giveBack()
  await shot(master,'incoming')
  await inspectTransfer(master,550,'master-transfer-description')
  await decide(rejected,175,'rejected')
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
  await decide(recall,207,'rejected')
  await shot(master,'recalled')
  const final=await contents()
  assert.equal(final.entries.length,2)
  assert.deepEqual(final.entries.map(e=>e.name),['Ключ','Карта маяка'])
  assert.deepEqual((await sheet()).data.values.items.sections[0].items,[])
  // Leave a hole before the magic weapon, so returning it cannot rely on its original slot.
  const versionBeforeWeapon=(await sheet()).version
  const blade={count:1,item_id:701,magic_item_id:719,desc:'Подарок маяка',proficient:true,
    stat_suggest_id:2,add_attacks:[{count:2}],params:{custom:7,magic:{
      remaining:2,attuned:true,bonus_transfer:2,use_cooldowns:{wave:3},selected_target:{name:'Страж'},weapon_use:1}}}
  await json(await master.request.post(inventory,{data:{
    source:'weapon',name:'Клинок',entry:blade,clientActionId:randomUUID(),
  }}))
  const weapon=(await contents()).entries[2]
  assert.equal(weapon.name,'Клинок прилива')
  assert.equal(weapon.slot,2)
  await master.waitForTimeout(1400)
  await shot(master,'weapon')
  await tap(master,239,264)
  await shot(master,'weapon-menu')
  await tap(master,151,372)
  await shot(master,'weapon-target')
  await tap(master,95,467)
  const pending=await contents()
  assert.equal(pending.transfers.length,1)
  assert.equal(pending.transfers[0].recipientCharUuid,hero)
  assert.equal(pending.transfers[0].entry.uid,weapon.id)
  assert.deepEqual(pending.entries,final.entries)
  await shot(master,'weapon-pending')
  const shift=await master.request.post(inventory+'/'+key.id+'/move',{data:{fromSlot:0,slot:3,targetEntryId:null}})
  assert.ok(shift.ok())
  async function answerWeapon(offer,accept){
    await open(owner,'/char/'+hero)
    await tap(owner,302,41)
    await tap(owner,125,190)
    await shot(owner,accept?'weapon-accept':'weapon-reject')
    const endpoint=actor+'/item-transfers/'+offer.id+'/resolve'
    const [answer]=await Promise.all([
      owner.waitForResponse(r=>r.request().method()==='POST'&&r.url()===endpoint,{timeout:8500}),
      tap(owner,accept?118:222,350),
    ])
    assert.equal((await json(answer)).transfer.status,accept?'accepted':'rejected')
    await master.waitForTimeout(1000)
  }
  await answerWeapon(pending.transfers[0],false)
  const back=await contents()
  assert.deepEqual(back.transfers,[])
  assert.deepEqual(back.entries.map(e=>[e.slot,e.name]),[[0,'Клинок прилива'],[1,'Карта маяка'],[3,'Ключ']])
  const {uid,...instance}=back.entries[0].entry
  assert.equal(uid,weapon.id)
  assert.deepEqual(instance,blade)
  assert.equal((await sheet()).version,versionBeforeWeapon)
  await shot(master,'weapon-back')
  await tap(master,55,264)
  await tap(master,151,372)
  await shot(master,'weapon-again')
  await tap(master,95,467)
  const [next]=(await contents()).transfers
  assert.ok(next.id>pending.transfers[0].id)
  assert.equal(next.entry.uid,back.entries[0].id)
  assert.equal(next.recipientCharUuid,hero)
  await answerWeapon(next,true)
  const delivered=await sheet()
  assert.equal(delivered.version,versionBeforeWeapon+1)
  const [actual]=delivered.data.values.weapon
  assert.equal(delivered.data.values.weapon.length,1)
  assert.deepEqual(actual,{...blade,uid:'transfer-'+next.id,proficient:false,stat_suggest_id:null,
    params:{custom:7,magic:{remaining:2,use_cooldowns:{wave:3}}}})
  assert.deepEqual((await contents()).entries,back.entries.slice(1))
  assert.deepEqual((await contents()).transfers,[])
  console.log('Magic weapon returned to first free slot and retained charges after acceptance')
}

async function catalogueWeapon({master,owner,uuid,room,contents,open}){
  await tap(master,214,309)
  await master.waitForTimeout(1000)
  await shot(master,'catalogue')
  await tap(master,330,95)
  await shot(master,'types')
  await tap(master,140,342)
  await shot(master,'weapons')
  await tap(master,124,212)
  await tap(master,333,884)
  await shot(master,'picked')
  await tap(master,333,884)
  await shot(master,'configure')
  await tap(master,330,657)
  await shot(master,'bases')
  await tap(master,78,805)
  await tap(master,326,882)
  assert.deepEqual((await contents()).entries,[])
  await tap(master,78,787)
  await shot(master,'rolled')
  await tap(master,329,884)
  await shot(master,'created')
  const {entries}=await contents()
  assert.equal(requests.filter(r=>r.endsWith(' POST /api/sessions/'+uuid+'/inventory')).length,1)
  assert.equal(entries.length,1)
  const [{entry,source}]=entries
  assert.equal(source,'weapon')
  const maximum=entry.params.magic.max_use
  assert.ok(Number.isInteger(maximum)&&maximum>=1&&maximum<=6)
  assert.deepEqual(entry,{uid:entry.uid,count:1,params:{magic:{max_use:maximum,remaining:maximum}},item_id:702,magic_item_id:719})
  await tap(master,50,268)
  await tap(master,151,372)
  await shot(master,'target')
  await tap(master,95,467)
  const {transfers:[offer]}=await contents()
  assert.equal(offer.recipientCharUuid,hero)
  await tap(owner,302,41)
  await tap(owner,125,190)
  await shot(owner,'decision')
  await tap(owner,118,350)
  await owner.waitForTimeout(1000)
  const saved=await json(await owner.request.get(actor))
  assert.deepEqual(saved.data.values.weapon,[{...entry,uid:'transfer-'+offer.id,proficient:false,stat_suggest_id:null}])
  assert.deepEqual((await contents()).entries,[])
  assert.deepEqual((await contents()).transfers,[])
  await open(owner,'/char/'+hero+'?tab=weapons')
  await shot(owner,'weapon')
  await tap(owner,143,555)
  await shot(owner,'action')
  // WeaponMechanic keeps up to three charges in its title row.
  await tap(owner,97,maximum<=3?654:694)
  await owner.waitForTimeout(1400)
  await shot(owner,'attack')
  const [write]=await Promise.all([
    owner.waitForResponse(r=>r.url()===actor+'/dice-roll'&&r.request().method()==='POST',{timeout:11000}),
    tap(owner,330,884),
  ])
  assert.ok(write.ok())
  await owner.waitForTimeout(1400)
  await shot(owner,'spent')
  const used=await json(await owner.request.get(actor))
  const state=used.data.values.weapon[0].params.magic
  assert.equal(used.version,saved.version+1)
  assert.equal(state.max_use,maximum)
  assert.equal(state.remaining,maximum-1)
  assert.equal(state.weapon_use.key,'wave')
  assert.equal(state.weapon_use.steps[0].status,'pending')
  await open(owner,'/char/'+hero+'?tab=weapons')
  await shot(owner,'restored')
  await tap(owner,156,482)
  await shot(owner,'damage')
  const [damageWrite]=await Promise.all([
    owner.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:11000}),
    tap(owner,330,884),
  ])
  assert.ok(damageWrite.ok())
  await shot(owner,'finished')
  const result=await json(await owner.request.get(actor))
  const current=result.data.values.weapon[0].params.magic
  assert.equal(result.version,used.version+1)
  assert.equal(current.max_use,maximum)
  assert.equal(current.remaining,maximum-1)
  assert.equal(current.weapon_use.id,state.weapon_use.id)
  const [line]=current.weapon_use.steps
  assert.equal(line.status,'rolled')
  const history=await json(await master.request.get(room+'/events'))
  const rolls=history.events.filter(e=>e.type==='dice_roll'&&e.data.weaponUseId===state.weapon_use.id)
  assert.equal(rolls.length,2,'Expected both attack and area damage in the chronicle')
  const damage=rolls.find(e=>e.data.damageRoll)?.data
  assert.equal(damage.stepKey,'line')
  assert.equal(damage.source.itemId,719)
  assert.equal(damage.source.instanceUid,'transfer-'+offer.id)
  assert.equal(damage.source.name,'Клинок прилива')
  assert.deepEqual(damage.savingThrow,{ability:2,dc:13,onSuccess:'half',results:[]})
  assert.deepEqual(damage.result,line.result)
  assert.ok(rolls.some(e=>e.data.attackRoll))
  const {applyWave}=await import('./weapon-area-postgres.mjs')
  await applyWave({origin,master,owner,hero,room,open,login,tap,shot,event:rolls.find(e=>e.data.damageRoll)})
  console.log('Catalogue weapon retained its base, charges and both rolls across reload')
}
