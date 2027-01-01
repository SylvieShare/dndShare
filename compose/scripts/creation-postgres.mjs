import {randomUUID} from 'node:crypto'
import {primaryActionY,waitForPrimaryAction,waitForCanvasLabel} from './canvas-actions.mjs'
import {wizardRecord} from './wizard-choices-smoke.mjs'
import {identity,fillV20} from './v20-review.mjs'
import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'
import {creationResponse} from './wizard-requests.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

// Real release bytes and HTTP, isolated PostgreSQL. Drop the first acknowledgement only.
const [origin,hero,kind]=process.argv.slice(2)
const edition={dnd:1,v20:2,red:3}[kind]
assert.ok(edition)
const {browser,newContext,requests,errors,login,tap,shot}=await sessionFixture(origin,hero,'creation-'+kind)
try{
  const page=await login('owner')
  if(kind==='v20')await page.setViewportSize({width:390,height:1280})
  const endpoint=origin+'/api/chars/creation/'
  const profile=await json(await page.request.put(origin+'/api/account/game-context',{data:{sourceVersionId:edition}}))
  assert.equal(profile.gameContext.sourceVersionId,edition)
  const open=async()=>{
    await page.goto(origin+'/chars/new',{waitUntil:'domcontentloaded'})
    await page.waitForSelector('canvas')
    await page.waitForSelector('#dnd-loading',{state:'detached'})
    if(kind==='v20')await waitForCanvasLabel(page,{x:18,y:80,width:140,height:45})
    else await waitForPrimaryAction(page,330,880)
  }
  await open()
  const scope=await profileRecords(page)
  const slot='account:'+scope.profile.user.id+':'+(kind==='red'?'red-wizard:':'wizard:')+edition
  await shot(page,'start')
  let sent
  await page.route(endpoint+'*',async route=>{
    const packet=route.request().postDataBuffer()
    const result=await route.fetch({postData:packet})
    sent={url:route.request().url(),packet,status:result.status(),body:await result.json()}
    await route.abort('connectionreset')
  },{times:1})
  if(kind==='v20'){
    await fillV20(page,tap)
    await shot(page,'name')
    const draft=await wizardRecord(page,slot)
    assert.deepEqual({char_name:draft.name,...draft.persona},identity,'V20 draft before submission')
    await page.setViewportSize({width:390,height:915})
    await waitForPrimaryAction(page,322,880)
    await tap(page,322,880)
  }else{
    await tap(page,286,34)
    const confirm=await primaryActionY(page,285,462,594)
    await shot(page,'confirm')
    await tap(page,285,confirm)
  }
  for(let i=0;i<80&&!sent;i++)await page.waitForTimeout(100)
  await shot(page,'lost')
  assert.equal(sent?.status,200,JSON.stringify(sent?.body))
  assert.ok(sent.body.uuid && sent.body.charId>0)
  assert.ok((await profileRecords(page)).keys.includes(slot+':creation'))
  await page.reload()
  await page.waitForSelector('canvas')
  await waitForPrimaryAction(page,278,560)
  await shot(page,'resume')
  if(kind==='dnd'){
    for(const [width,height] of [[834,1100],[1440,980],[390,915]]){
      await page.setViewportSize({width,height})
      await page.waitForTimeout(500)
      await shot(page,'resume-'+width)
    }
    await tap(page,114,487)
    await shot(page,'forget')
    await tap(page,140,523)
    assert.ok((await profileRecords(page)).keys.includes(slot+':creation'))
    await shot(page,'cancel')
  }
  const before=await json(await page.request.get(origin+'/api/chars'))
  assert.equal(before.chars.length,2)
  assert.ok(!requests.some(row=>row.includes('PUT /api/chars/creation/')))
  const repeated=page.waitForResponse(creationResponse,{timeout:10000})
  await tap(page,276,560)
  const response=await repeated
  assert.equal(response.url(),sent.url)
  assert.ok(response.request().postDataBuffer().equals(sent.packet))
  assert.deepEqual(await json(response),sent.body)
  await page.waitForURL(address=>address.href.endsWith('/char/'+sent.body.uuid),{timeout:10000})
  await page.waitForTimeout(1400)
  await shot(page,'created')
  const saved=await json(await page.request.get(origin+'/api/char/'+sent.body.uuid))
  assert.equal(saved.sourceVersionId,edition)
  assert.equal(saved.userId,scope.profile.user.id)
  assert.equal(saved.publicVisible,true)
  assert.deepEqual(saved.data.values,JSON.parse(sent.packet.toString()).data.values)
  if(kind==='v20')assert.deepEqual(saved.data.values,identity)
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1800)
  await shot(page,'reopened')
  assert.equal(requests.filter(row=>row.includes('PUT /api/chars/creation/')).length,1)
  const final=await profileRecords(page)
  assert.ok(!final.keys.includes(slot) && !final.keys.includes(slot+':creation'))
  assert.ok(!requests.some(row=>row.endsWith('POST /api/chars')))
  // The initiator retains ownership of the new character through every visibility change.
  const reader=await login('guest')
  const anonymous=await newContext()
  const target=origin+'/api/char/'+sent.body.uuid
  let version=saved.version
  const access=async published=>{
    for(const client of [reader,anonymous])for(const suffix of ['', '/version']){
      const read=await client.request.get(target+suffix)
      assert.equal(read.status(),published?200:401,kind+' reader '+suffix)
      if(published){
        const result=await read.json()
        assert.equal(result.version,version)
        if(!suffix)assert.deepEqual(result.data,saved.data)
      }
    }
    const namePath={dnd:['name'],v20:['char_name'],red:['identity','handle']}[kind]
    const edit=await reader.request.patch(target+'/data',{data:{
      baseVersion:version,mutationId:randomUUID(),
      patches:[{op:'set',path:['values',...namePath],value:'Другое имя'}],
    }})
    assert.equal(edit.status(),401)
    const change=await reader.request.put(target+'/public',{data:{publicVisible:!published}})
    assert.equal(change.status(),401)
  }
  await access(true)
  for(const publicVisible of [false,true,false]){
    assert.equal((await page.request.put(target+'/public',{data:{publicVisible}})).status(),204)
    version++
    await access(publicVisible)
    const current=await json(await page.request.get(target))
    assert.deepEqual(current,{...saved,publicVisible,version})
  }
  assert.deepEqual(errors,[])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
