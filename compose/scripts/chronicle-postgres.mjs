import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,players,shot,tap,actor}=await sessionFixture(origin,hero,'chronicle')
try{
  const {owner,peer,master,room,uuid}=await players()
  const player=peer.page
  const to=origin+'/api/char/'+peer.id
  const read=async(page,path)=>json(await page.request.get(path))
  const initial=await read(owner.page,actor)
  const recipient=await read(player,to)
  const offer=async version=>json(await owner.page.request.post(actor+'/item-transfers',{data:{
    sessionUuid:uuid,recipientCharUuid:peer.id,entryUid:'chalk',purpose:'transfer',source:'items',
    version,clientActionId:randomUUID(),
  }}))
  const {transfer}=await offer(initial.version)
  assert.equal(transfer.status,'pending')
  const history=origin+'/sessions/'+uuid+'?view=events'
  async function open(){
    const connected=master.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await master.goto(history)
    await connected
    await master.waitForTimeout(1400)
  }
  await master.setViewportSize({width:390,height:1180})
  await open()
  await tap(master,310,978)
  await shot(master,'pending')
  await tap(player,300,41)
  await shot(player,'inbox')
  await tap(player,127,190)
  await shot(player,'decision')
  const approve=room+'/events/'+transfer.eventId+'/approve'
  const resolve=to+'/item-transfers/'+transfer.id+'/resolve'
  const status=()=>master.screenshot({clip:{x:45,y:395,width:319,height:111}})
  const pending=await status()
  const check=event=>master.waitForResponse(r=>r.url()===room+'/events?after='+event+'&limit=1'&&r.ok(),{timeout:10000})
  let rejected
  const {promise:held,resolve:signal}=Promise.withResolvers()
  const {promise:resumed,resolve:resume}=Promise.withResolvers()
  await master.route(approve,async route=>{
    signal()
    await resumed
    await route.continue()
  },{times:1})
  const delayed=master.waitForResponse(r=>r.url()===approve,{timeout:16000})
  try{
    await tap(master,92,452)
    await Promise.race([held,master.waitForTimeout(5000).then(()=>{throw Error('Missing approval')})])
    const [answer]=await Promise.all([
      player.waitForResponse(r=>r.url()===resolve,{timeout:7500}),
      tap(player,221,324),
    ])
    assert.equal((await json(answer)).transfer.status,'rejected')
    await master.waitForTimeout(800)
    rejected=await status()
    assert.ok(!pending.equals(rejected),'Live rejection did not replace the controls')
    await shot(master,'rejected')
  }finally{resume()}
  assert.equal((await delayed).status(),409)
  await master.waitForTimeout(1200)
  await shot(master,'stale')
  const afterConflict=await status()
  await open()
  await shot(master,'fresh')
  assert.ok(afterConflict.equals(rejected),'Stale approval overrode the recipient decision')
  assert.ok(afterConflict.equals(await status()),'Reload showed a different result')
  const rows=sheet=>sheet.data.values.items.sections.flatMap(s=>s.items).map(i=>[i.uid,i.count])
  const returned=await read(owner.page,actor)
  assert.deepEqual(rows(returned),[['chalk',3]])
  assert.equal(returned.version,initial.version+2)
  assert.deepEqual(rows(await read(player,to)),[])
  assert.equal((await read(player,to)).version,recipient.version)
  assert.equal(requests.filter(s=>s.endsWith('/events/'+transfer.eventId+'/approve')).length,1)
  assert.equal(requests.filter(s=>s==='guest 200 GET /api/sessions/'+uuid+'/events').length,1)

  // A new reservation of the same stack must use its own event, including after a lost response.
  const second=(await offer(returned.version)).transfer
  assert.ok(second.eventId>transfer.eventId)
  const next=room+'/events/'+second.eventId+'/approve'
  let attempts=0
  await master.route(next,async route=>{
    attempts++
    const result=await json(await route.fetch())
    assert.equal(result.transfer.id,second.id)
    assert.equal(result.transfer.status,'accepted')
    await route.abort('failed')
  })
  await master.waitForTimeout(1400)
  await shot(master,'second')
  const [reconciled]=await Promise.all([check(second.eventId),tap(master,92,452)])
  const updates=(await json(reconciled)).updates
  assert.equal(updates.find(row=>row.id===second.eventId).data.status,'accepted')
  assert.equal(updates.find(row=>row.id===transfer.eventId).data.status,'rejected')
  await master.waitForTimeout(1000)
  await shot(master,'accepted')
  const accepted=await status()
  assert.ok(!accepted.equals(rejected))
  await open()
  assert.ok(accepted.equals(await status()))
  assert.equal(attempts,1)
  const delivered=await read(player,to)
  assert.deepEqual(rows(delivered),[['transfer-'+second.id,3]])
  assert.equal(delivered.version,recipient.version+1)
  assert.deepEqual(rows(await read(owner.page,actor)),[])
  assert.equal((await read(owner.page,actor)).version,initial.version+3)
  assert.deepEqual(errors,['guest 409 /api/sessions/'+uuid+'/events/'+transfer.eventId+'/approve'])
  console.log('Concurrent rejection and lost approval reconciled without duplicate writes')
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
