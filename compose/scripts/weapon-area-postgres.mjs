import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {json} from './postgres-session.mjs'

export async function applyWave({origin,master,owner,hero,room,open,login,tap,shot,event}){
  const peer=await login('peer')
  const {chars}=await json(await peer.request.get(origin+'/api/chars'))
  const [{id,uuid}]=chars
  assert.equal((await peer.request.post(room+'/join',{data:{charId:id,replaceExisting:false}})).status(),204)
  const target=charUuid=>({kind:'character',charUuid})
  const save=(charUuid,total)=>({target:target(charUuid),result:{total,parts:[{kind:'dice',sides:20,rolls:[total]}]}})
  const saves=room+'/events/'+event.id+'/saves'
  const data={results:[save(hero,12),save(uuid,13)]}
  assert.equal((await owner.request.post(saves,{data})).status(),403)
  const result=await json(await master.request.post(saves,{data}))
  assert.deepEqual(result.event.data.savingThrow.results.map(r=>r.success),[false,true])
  await open(master,new URL(room).pathname.slice(4)+'?view=events')
  await shot(master,'wave')
  await tap(master,132,769)
  await master.waitForTimeout(900)
  await shot(master,'targets')
  const readSheet=async(page,id)=>json(await page.request.get(origin+'/api/char/'+id))
  const a=await readSheet(owner,hero),b=await readSheet(peer,uuid)
  await tap(master,81,355)
  await tap(master,81,490)
  await shot(master,'selected')
  const endpoint=room+'/impacts'
  const [response]=await Promise.all([
    master.waitForResponse(r=>r.url()===endpoint&&r.request().method()==='POST',{timeout:8500}),
    tap(master,270,640),
  ])
  const packet=response.request().postDataJSON()
  const receipt=await json(response)
  assert.equal(packet.eventId,event.id)
  assert.equal(packet.targets.length,2)
  assert.equal(packet.targets.find(t=>t.target.charUuid===hero)?.outcome,'failure')
  assert.equal(packet.targets.find(t=>t.target.charUuid===uuid)?.outcome,'success')
  const amount=event.data.result.total
  assert.ok(amount>=2&&amount<=12)
  const verify=async()=>{
    for(const [page,id,original,loss] of [[owner,hero,a,amount],[peer,uuid,b,Math.floor(amount/2)]]){
      const updated=await readSheet(page,id)
      assert.equal(updated.version,original.version+1)
      assert.equal(updated.data.values.hp.current,original.data.values.hp.current-loss)
      const row=receipt.event.data.impacts.find(i=>i.key==='char:'+id)
      assert.equal(row.hpLost,loss)
      assert.equal(row.after.current,updated.data.values.hp.current)
    }
  }
  await verify()
  await shot(master,'applied')
  assert.equal((await owner.request.post(endpoint,{data:packet})).status(),403)
  const replay=await json(await master.request.post(endpoint,{data:packet}))
  assert.deepEqual(replay.event.data.impacts,receipt.event.data.impacts)
  assert.equal((await master.request.post(endpoint,{data:{...packet,clientActionId:randomUUID()}})).status(),400)
  assert.equal((await master.request.post(endpoint,{data:{...packet,targets:packet.targets.slice(0,1)}})).status(),400)
  await verify()
  await open(master,new URL(room).pathname.slice(4)+'?view=events')
  await shot(master,'reopened')
  const history=await json(await master.request.get(room+'/events'))
  const persisted=history.events.find(row=>row.id===event.id)
  assert.deepEqual(persisted.data.impacts,receipt.event.data.impacts)
  assert.equal(persisted.data.impacts.length,2)
  console.log('Wave applied once',amount,Math.floor(amount/2))
}
