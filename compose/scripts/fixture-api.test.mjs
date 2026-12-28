import {test} from 'node:test'
import assert from 'node:assert/strict'
import http from 'node:http'
import fs from 'node:fs'
import {fixtureApi} from './fixture-api.mjs'

async function localApi(t) {
  const api=fixtureApi(true)
  const server=http.createServer((req,res)=>api.handle(req,res))
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
  t.after(()=>{server.closeAllConnections();server.close()})
  const origin='http://127.0.0.1:'+server.address().port
  return (path,options={})=>fetch(origin+'/api/'+path,{signal:AbortSignal.timeout(6000),...options})
}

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
