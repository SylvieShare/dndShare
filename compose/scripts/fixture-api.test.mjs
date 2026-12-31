import {test} from 'node:test'
import assert from 'node:assert/strict'
import {fixtureServer} from './fixture-server.mjs'
import fs from 'node:fs'
import {fixtureApi} from './fixture-api.mjs'

async function localApi(t,options,signedIn=true) {
  const api=fixtureApi(signedIn,options)
  const server=fixtureServer(api)
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
  t.after(()=>{server.closeAllConnections();server.close()})
  const origin='http://127.0.0.1:'+server.address().port
  return (path,options={})=>fetch(origin+'/api/'+path,{signal:AbortSignal.timeout(6000),...options})
}

test('personal journals persist across reads and are scoped by sheet and owner',async t=>{
  const api=await localApi(t)
  const create={method:'POST',body:'{}'}
  const read=async()=>await (await api('char/hero/journal')).json()
  assert.equal((await read()).journal,null)
  const created=await api('char/hero/journals',create)
  assert.equal(created.status,201)
  const first=await created.json()
  assert.equal(first.canEdit,true)
  assert.equal(first.journal.name,'Личный дневник')
  assert.deepEqual((await read()).journal,first.journal)
  assert.equal((await (await api('char/hero/journals',create)).json()).journal.uuid,first.journal.uuid)
  assert.equal((await (await api('char/portrait/journal')).json()).journal,null)
  const other=await localApi(t,{configure:data=>{data.hero.userId=8}})
  assert.equal((await other('char/hero/journals',create)).status,403)
  const viewer=await (await other('char/hero/journal')).json()
  assert.equal(viewer.canSelectSource,false)
  assert.equal(viewer.journal,null)
})

test('lost sheet receipt disconnects after commit and returns the original change on retry',async t=>{
  const accepted=[]
  const api=await localApi(t,{beforeSheetReceipt:(id,receipt)=>{
    assert.equal(id,'hero')
    accepted.push(receipt)
    return 'disconnect'
  }})
  const actor='char/hero'
  const {version}=await (await api(actor)).json()
  const packet={baseVersion:version,mutationId:'lost-portrait',metadata:[],
    patches:[{op:'set',path:['values','ava'],value:{upload_id:12}}]}
  const send=()=>api(actor+'/data',{method:'PATCH',body:JSON.stringify(packet)})
  await assert.rejects(send,/fetch failed/)
  const replay=await send()
  assert.equal(replay.status,200)
  assert.equal(accepted.length,1)
  assert.deepEqual(await replay.json(),accepted[0])
  const changes=(await (await api(actor+'/history')).json()).changes
  assert.equal(changes.filter(row=>row.mutationId===packet.mutationId).length,1)
  assert.equal((await (await api(actor)).json()).version,version+1)
})

test('map writes, uploads and logout are scoped to one fixture instance',async t=>{
  const first=await localApi(t),other=await localApi(t)
  const map=await (await first('maps/library')).json()
  const changed=await first('maps/library',{method:'PATCH',body:JSON.stringify({
    mutationId:'unit-test-map',baseVersion:map.revision,patches:[{op:'set',path:['name'],value:'Архив'}]
  })})
  assert.equal(changed.status,200)
  assert.equal((await (await first('maps/library')).json()).name,'Архив')
  assert.deepEqual(await (await other('maps/library')).json(),map)
  const png=fs.readFileSync(new URL('../decals/rune.png',import.meta.url))
  const form=new FormData()
  form.append('name','Печать')
  form.append('category','custom')
  form.append('image',new Blob([png],{type:'image/png'}),'seal.png')
  const uploaded=await first('maps/decals',{method:'POST',body:form})
  assert.equal(uploaded.status,201)
  const image=await uploaded.json()
  assert.equal(image.name,'Печать')
  assert.deepEqual(await (await first('maps/decals')).json(),[image])
  assert.deepEqual(await (await other('maps/decals')).json(),[])
  const asset=await first('map-decal-images/'+image.id)
  assert.deepEqual(Buffer.from(await asset.arrayBuffer()),png)
  assert.equal((await first('user/logout',{method:'POST'})).status,204)
  assert.equal((await (await first('user/checkAuth')).json()).auth,false)
  assert.equal((await (await other('user/checkAuth')).json()).auth,true)
})

test('the public screen stream receives the next display change',async t=>{
  const call=await localApi(t)
  const response=await call('public/sessions/DEMO/map-events')
  assert.equal(response.headers.get('content-type'),'text/event-stream')
  const reader=response.body.getReader()
  try {
    const next=async()=>new TextDecoder().decode((await reader.read()).value)
    assert.match(await next(),/data: refresh/)
    const {display}=await (await call('sessions/table/maps')).json()
    const result=await call('sessions/table/map-display',{method:'PUT',body:JSON.stringify({
      revision:display.revision,mapId:'copy',visible:true
    })})
    assert.equal(result.status,200)
    assert.equal((await result.json()).revision,display.revision+1)
    assert.match(await next(),/data: refresh/)
  } finally {await reader.cancel()}
})

test('manual impact is atomic, repeated receipts do not duplicate NPC history',async t=>{
  const api=await localApi(t)
  const hit=async body=>api('sessions/table/impacts',{method:'POST',body:JSON.stringify(body)})
  const npc={target:{kind:'npc',npcUid:'npc-1',encounterId:72}}
  const player={target:{kind:'character',charUuid:'hero'}}
  const packet={clientActionId:'a',targets:[npc,player],amount:8}
  assert.equal((await hit({...packet,targets:[npc,npc]})).status,400)
  const first=await (await hit(packet)).json()
  assert.equal(first.event.data.impacts[0].after.current,6)
  assert.equal(first.event.data.impacts[1].after.current,15)
  assert.deepEqual(await (await hit(packet)).json(),first)
  assert.equal((await hit({...packet,amount:10})).status,400)
  const row=(await (await api('sessions/table/encounter')).json()).data.combatants[0]
  assert.equal(row.hpCurrent,6)
  assert.equal(row.impactHistory.length,1)
})

test('screen keeps the owner selection private and rejects an outdated show request',async t=>{
  const api=await localApi(t)
  const endpoint='sessions/table/presentation'
  const original=await (await api(endpoint)).json()
  const put=changes=>api(endpoint,{method:'PUT',body:JSON.stringify({...original,...changes})})
  const publicScreen=async()=> (await api('public/sessions/DEMO/presentation')).json()
  const v=original.revision
  assert.equal((await put({visible:false,expectedRevision:v})).status,200)
  const hidden=await publicScreen()
  assert.ok(!('material' in hidden)&&!('materialId' in hidden))
  assert.equal((await put({visible:true,expectedRevision:v})).status,409)
  assert.equal((await put({visible:true,expectedRevision:v+1,expectedMaterialVersion:'stale'})).status,409)
  assert.equal((await publicScreen()).visible,false)
  assert.equal((await put({visible:true,expectedRevision:v+1,expectedMaterialVersion:'fixture-v1'})).status,200)
  const {material}=await publicScreen()
  assert.equal(material.id,22)
  for(const field of ['relations','editVersion','assetId','scenarioUsages'])assert.ok(!(field in material))
})

test('published maps are immutable, subscriptions gate copying, and snapshots survive unsubscribe',async t=>{
  const api=await localApi(t)
  const post=(path,input={})=>api(path,{method:'POST',body:JSON.stringify(input)})
  const rows=async scope=>await (await api('maps?scope='+scope)).json()
  const [original]=await rows('own')
  assert.equal((await post('maps/library/publish',{revision:original.revision+1})).status,409)
  const published=await (await post('maps/library/publish',{revision:original.revision})).json()
  assert.equal(published.revision,original.revision+1)
  assert.equal((await api('maps/library',{method:'PATCH',body:'{}'})).status,403)
  assert.equal((await rows('catalogue')).length,2)
  assert.equal((await post('maps/catalogue/copy')).status,403)
  assert.equal((await post('sessions/table/maps',{mapId:'catalogue'})).status,403)
  for(let i=0;i<2;i++)assert.ok((await api('maps/subscriptions/catalogue',{method:'PUT'})).ok)
  assert.equal((await rows('subscriptions')).length,1)
  const copy=await (await post('maps/catalogue/copy')).json()
  assert.equal(copy.owned,true)
  assert.equal(copy.publishedAt,null)
  const snapshot=await (await post('sessions/table/maps',{mapId:'catalogue'})).json()
  assert.equal(snapshot.source.id,'catalogue')
  await api('maps/subscriptions/catalogue',{method:'DELETE'})
  assert.equal((await rows('subscriptions')).length,0)
  assert.deepEqual((await (await api('sessions/table/maps')).json()).maps.at(-1),snapshot)
  assert.deepEqual((await (await api('maps/'+copy.id)).json()).document,snapshot.document)
})

test('dictionary ownership, publication and removal are checked before a write',async t=>{
  const send=await localApi(t)
  const change={method:'PUT',body:JSON.stringify({value:'Edited'})}
  assert.equal((await send('suggest/1/24',change)).status,401)
  const row=await (await send('suggest/1',{method:'POST',body:JSON.stringify({value:'Personal'})})).json()
  const path='suggest/1/'+row.id
  assert.equal((await (await send(path,change)).json()).value,'Edited')
  assert.equal((await send(path+'/make-base',{method:'POST'})).status,403)
  assert.equal((await send(path,{method:'DELETE'})).status,204)
  assert.equal((await send(path,change)).status,404)
  const curator=await localApi(t,{configure:d=>d.user.roles.push('HANDBOOK_ADMIN')})
  const own=await (await curator('suggest/1',{method:'POST',body:JSON.stringify({value:'Owned'})})).json()
  const shared=await curator('suggest/1/'+own.id+'/make-base',{method:'POST'})
  assert.equal(shared.status,200)
  assert.equal((await shared.json()).userId,undefined)
})

test('dictionary upload stays detached until an explicit edit and clearing preserves the word',async t=>{
  const send=await localApi(t)
  const path='suggest/1/88'
  const upload=()=>{
    const fd=new FormData()
    fd.append('file',new Blob(['<svg viewBox="0 0 24 24"><path d="M1 1L4 5"/></svg>'],{type:'image/svg+xml'}),'icon.svg')
    return send(path+'/svg',{method:'POST',body:fd})
  }
  assert.equal((await upload()).status,401)
  await send('suggest/1',{method:'POST',body:JSON.stringify({value:'Word'})})
  const {svg_id}=await (await upload()).json()
  const read=async()=> (await (await send('suggest/1')).json()).items.find(w=>w.id===88)
  assert.equal((await read()).svg,undefined)
  const edit=(svgChanged,svgId)=>send(path,{method:'PUT',body:JSON.stringify({value:'Word',svgChanged,svgId})})
  assert.equal((await edit(true,3445)).status,400)
  assert.equal((await edit(true,svg_id)).status,200)
  await edit(false,null)
  assert.equal((await read()).svgId,svg_id)
  assert.ok((await read()).svg.startsWith('<svg'))
  await edit(true,null)
  assert.equal((await read()).svg,null)
  assert.equal((await read()).value,'Word')
})

test('catalogue retries use the original entity and refuse a different request or a removed record',async t=>{
  const send=await localApi(t)
  const base='handbook/creations/757b14f0-e1aa-45b0-a6af-e0d29a3d9241/'
  const create=(path,body)=>send(base+path,{method:'PUT',body:JSON.stringify(body)})
  const payload={value:'Test'}
  const row=await (await create('suggest/1',payload)).json()
  assert.equal((await (await create('suggest/1',payload)).json()).id,row.id)
  assert.equal((await create('items',{typeId:8,name:'Test'})).status,409)
  assert.equal((await create('suggest/1',{value:'Other'})).status,409)
  assert.equal((await send('suggest/1/'+row.id,{method:'DELETE'})).status,204)
  assert.equal((await create('suggest/1',payload)).status,409)
})

test('two-player room scopes private sheets and binds receipt keys to the original request',async t=>{
  const get=await localApi(t,{configure:data=>{
    data.exchangePeers=true
    data.courier.data.values.money.amounts={72:9}
  }})
  const recipient={headers:{'x-test-role':'recipient'}}
  assert.equal((await get('char/courier',recipient)).status,403)
  assert.equal((await get('char/peer')).status,403)
  const roster=await (await get('sessions/mail',recipient)).json()
  assert.equal(roster.myCharUuid,'peer')
  assert.deepEqual(roster.participants[0].data.values,{name:'Аврора'})
  const transfer={sessionUuid:'mail',recipientCharUuid:'peer',clientActionId:'first',version:4,currencyId:72,amount:6}
  const submit=body=>get('char/courier/money-transfers',{method:'POST',body:JSON.stringify(body)})
  const first=await submit(transfer)
  assert.ok(first.ok)
  assert.deepEqual(await (await submit(transfer)).json(),await first.json())
  assert.equal((await submit({...transfer,amount:7})).status,409)
  const sender=await (await get('char/courier')).json()
  const peer=await (await get('char/peer',recipient)).json()
  assert.deepEqual([sender.version,peer.version],[5,2])
  assert.deepEqual([sender.data.values.money.amounts[72],peer.data.values.money.amounts[72]],[3,11])
})

test('the display fixture exposes public reads without personal session access',async t=>{
  const get=await localApi(t,{},false)
  for(const path of ['SHOW/presentation','SHOW/encounter','DEMO/map']){
    assert.equal((await get('public/sessions/'+path)).status,200)
    assert.equal((await get('public/sessions/'+path,{method:'PATCH',body:'{}'})).status,401)
  }
  for(const path of ['sessions/table','sessions/table/encounter','chars'])
    assert.equal((await get(path)).status,401)
})

test('character creation resolves only active icon uploads owned by the account',async t=>{
  let fixture
  const api=await localApi(t,{configure:data=>{fixture=data}})
  const png=fs.readFileSync(new URL('../decals/rune.png',import.meta.url))
  const upload=async position=>{
    const form=new FormData()
    if(position==='before')form.append('purpose','character_icon')
    form.append('file',new Blob([png],{type:'image/png'}),'character_icon.png')
    if(position==='after')form.append('purpose','character_icon')
    const response=await api('storage/images',{method:'POST',body:form})
    assert.equal(response.status,200)
    return (await response.json()).upload_id
  }
  const create=id=>api('chars',{method:'POST',body:JSON.stringify({
    templateId:1,sourceVersionId:1,iconImageUploadId:id,data:{values:{name:'Руна'}}})})
  const initial=(await (await api('chars')).json()).chars.length
  assert.equal((await create(await upload('absent'))).status,400)
  const id=await upload('after')
  const owner=fixture.user.id
  fixture.user.id=owner+1
  assert.equal((await create(id)).status,400)
  fixture.user.id=owner
  fixture.uploads.delete(id)
  assert.equal((await create(id)).status,400)
  assert.equal((await (await api('chars')).json()).chars.length,initial)
  for(const order of ['before','after']){
    const uploadId=await upload(order)
    const result=await create(uploadId)
    assert.equal(result.status,200)
    const {uuid}=await result.json()
    const saved=await (await api('char/'+uuid)).json()
    assert.equal(saved.iconImageId,uploadId)
    assert.equal(saved.iconImageUrl,'/api/storage/images/'+uploadId)
    assert.equal(saved.iconImageUploadId,undefined)
  }
})

test('resource revocation rejects both the change and its event but keeps personal edits available',async t=>{
  const api=await localApi(t,{revokeResource:true,recordSheetEvents:true})
  const read=async path=>(await api(path)).json()
  const actor='char/hero'
  const original=await read(actor)
  const packet={mutationId:'withdrawn',baseVersion:original.version,
    patches:[{op:'set',path:['values','resources'],value:[{title:'Печати',value:2,total:4}]}],
    metadata:[{events:[{sessionUuid:'table',type:'resource_used'}]}]}
  const send=body=>api(actor+'/data',{method:'PATCH',body:JSON.stringify(body)})
  assert.equal((await read(actor+'/sessions')).sessions.length,1)
  assert.equal((await send(packet)).status,403)
  assert.deepEqual((await read(actor+'/sessions')).sessions,[])
  assert.deepEqual(await read(actor),original)
  assert.equal((await send({...packet,mutationId:'personal',metadata:[]})).status,200)
  assert.equal((await read(actor)).data.values.resources[0].value,2)
  assert.deepEqual((await read('sessions/table/events')).events,[])
})
