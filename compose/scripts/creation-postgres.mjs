import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'
import {creationResponse} from './wizard-requests.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

// Real release bytes and HTTP, isolated PostgreSQL. Drop the first acknowledgement only.
const [origin,hero,kind]=process.argv.slice(2)
const edition={dnd:1,v20:2,red:3}[kind]
assert.ok(edition)
const {browser,requests,errors,login,tap,shot}=await sessionFixture(origin,hero,'creation-'+kind)
try{
  const page=await login('owner')
  const identity={char_name:'Мира',clan:'Тореадор',nature:'Художник',mask:'Мечтатель',
    persona:'Архивариус',sire:'Роза',clan_weakness:'Красота',notes:'Ключ в архиве'}
  if(kind==='v20')await page.setViewportSize({width:390,height:1280})
  const endpoint=origin+'/api/chars/creation/'
  const profile=await json(await page.request.put(origin+'/api/account/game-context',{data:{sourceVersionId:edition}}))
  assert.equal(profile.gameContext.sourceVersionId,edition)
  const open=async()=>{
    await page.goto(origin+'/chars/new',{waitUntil:'domcontentloaded'})
    await page.waitForSelector('canvas')
    await page.waitForSelector('#dnd-loading',{state:'detached'})
    await page.waitForTimeout(2100)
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
    const rows=[154,425,496,568,640,713,795,928]
    for(const [i,value] of Object.values(identity).entries()){
      await tap(page,112,rows[i])
      await page.keyboard.insertText(value)
      await page.waitForTimeout(180)
    }
    await shot(page,'name')
    await page.setViewportSize({width:390,height:915})
    await page.waitForTimeout(700)
    await tap(page,322,880)
  }else{
    await tap(page,286,34)
    await shot(page,'confirm')
    await tap(page,285,510)
  }
  for(let i=0;i<80&&!sent;i++)await page.waitForTimeout(100)
  await shot(page,'lost')
  assert.equal(sent?.status,200,JSON.stringify(sent?.body))
  assert.ok(sent.body.uuid && sent.body.charId>0)
  assert.ok((await profileRecords(page)).keys.includes(slot+':creation'))
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2300)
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
  assert.deepEqual(errors,[])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
