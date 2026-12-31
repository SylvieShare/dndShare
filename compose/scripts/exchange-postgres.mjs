import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {json,sessionFixture} from './postgres-session.mjs'
import {playExchange} from './exchange-pair.mjs'

const [origin,hero,decision]=process.argv.slice(2)
const {browser,requests,errors,players,shot,tap}=await sessionFixture(origin,hero,'exchange-'+decision)
try{
  const {owner,peer,master,room,uuid}=await players()
  const actor=id=>origin+'/api/char/'+id
  const reject=decision==='rejected'
  const removed=reject?owner:peer
  const {chars}=await json(await removed.page.request.get(origin+'/api/chars'))
  const charId=chars.find(c=>c.uuid===removed.id).id
  const kick=()=>master.request.delete(room+'/participants/'+charId)
  async function whileReserved(transfer){
    for(const player of [owner,peer]){
      assert.equal((await player.page.request.delete(room+'/leave')).status(),409)
      const pending=await json(await player.page.request.get(actor(player.id)+'/item-transfers'))
      assert.deepEqual(pending.transfers.map(t=>[t.id,t.status]),[[transfer.id,'pending']])
    }
    assert.equal((await kick()).status(),409)
    for(const player of [owner,peer]){
      assert.equal((await json(await player.page.request.get(room))).myCharUuid,player.id)
    }
  }
  const capture=async(name,delay=0)=>{
    await owner.page.waitForTimeout(delay)
    await shot(owner.page,name)
  }
  const partyIcon=()=>removed.page.screenshot({clip:{x:278,y:24,width:40,height:24}})
  const present=await partyIcon()
  await playExchange({page:owner.page,receiver:peer.page,url:origin+'/',tap,senderId:hero,
    recipientId:peer.id,reject,whileReserved,capture,shot:name=>shot(peer.page,'receiver-'+name)})
  const expected=['peer 503 /api/char/'+peer.id]
  assert.deepEqual(errors,expected)
  async function reopen(inRoom){
    const membership=removed.page.waitForResponse(r=>r.url()===actor(removed.id)+'/sessions'&&r.ok(),{timeout:20000})
    await removed.page.reload({waitUntil:'domcontentloaded'})
    assert.deepEqual((await (await membership).json()).sessions.map(s=>s.uuid),inRoom?[uuid]:[])
    await removed.page.waitForTimeout(1200)
    await shot(removed.page,inRoom?'rejoined':'outside-room')
    assert.equal((await partyIcon()).equals(present),inRoom,'Session button does not reflect membership')
  }
  const denied=removed.page.waitForResponse(r=>r.url()===room && r.status()===403,{timeout:12000})
  assert.equal((await kick()).status(),204)
  await denied
  assert.equal((await removed.page.request.get(room)).status(),403)
  const before=await json(await owner.page.request.get(actor(hero)))
  const stale=await owner.page.request.post(actor(hero)+'/item-transfers',{data:{
    sessionUuid:uuid,recipientCharUuid:peer.id,entryUid:'rope',purpose:'transfer',source:'items',
    version:before.version,clientActionId:randomUUID(),
  }})
  assert.equal(stale.status(),404)
  const after=await json(await owner.page.request.get(actor(hero)))
  assert.equal(after.version,before.version)
  assert.deepEqual(after.data.values.items,before.data.values.items)
  const checkpoint=requests.length
  await reopen(false)
  assert.ok(!requests.slice(checkpoint).some(r=>r.startsWith((reject?'owner':'peer')+' ')&&r.includes('/sessions/'+uuid)))
  expected.push((reject?'owner':'peer')+' 403 /api/sessions/'+uuid)
  assert.deepEqual(errors,expected)
  const joined=await removed.page.request.post(room+'/join',{data:{charId,replaceExisting:false}})
  assert.equal(joined.status(),204)
  const connected=removed.page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
  await Promise.all([reopen(true),connected])
  assert.equal((await json(await removed.page.request.get(room))).myCharUuid,removed.id)
  assert.deepEqual((await json(await removed.page.request.get(actor(removed.id)+'/item-transfers'))).transfers,[])
  assert.deepEqual(errors,expected)
  console.log('Reservation prevented exit and removal, membership restored after decision',decision)
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
