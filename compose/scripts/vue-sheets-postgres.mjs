import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {sessionFixture,json} from './postgres-session.mjs'
import {waitForCanvasLabel,waitForPrimaryAction} from './canvas-actions.mjs'
import {verifyUnknownSheet} from './sheet-loading-smoke.mjs'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'

const [origin,hero,kind]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor}=await sessionFixture(origin,hero,'vue-'+kind)
try{
  const owner=await login('owner'),reader=await login('guest')
  if(process.env.DND_WIZARD_BASELINE==='1' && ['2014','2024'].includes(kind)){
    const cases=JSON.parse(readFileSync(new URL('../fixtures/verified/legacy/catalogue-filters.json',import.meta.url)))
      .filter(row=>row.edition===kind)
    assert.equal(cases.length,7)
    for(const row of cases){
      const params=new URLSearchParams({sourceId:1,sourceVersionId:row.version,typeId:row.type,limit:500,
        filters:JSON.stringify(row.filters)})
      const {items}=await json(await owner.request.get(origin+'/api/items?'+params))
      assert.deepEqual(items.map(item=>item.id).sort((a,b)=>a-b),row.expected,JSON.stringify(row.filters))
    }
    console.log('Verified',cases.length,'PostgreSQL catalogue filters for',kind)
  }
  const read=async()=>json(await owner.request.get(actor))
  const initial=await read()
  const red=kind==='red',vampire=kind==='v20'
  const startTab=vampire?'base':'personality'
  assert.equal((await reader.request.get(actor)).status(),401)
  assert.equal(initial.templateName,red?'CYBERPUNK_RED':vampire?'VTM20':'DND5')
  if(red) {
    const {netrunning,inventory}=initial.data.values
    assert.ok(netrunning.loadedPrograms.length>0)
    const entries=new Set(inventory.entries.map(row=>row.uid))
    assert.ok(entries.has(netrunning.deckUid))
    for(const program of netrunning.loadedPrograms)assert.ok(entries.has(program.entryUid))
  }else assert.equal(initial.sourceVersion,vampire?'V20':kind)
  for(const device of ['mobile','desktop']){
    const result=await owner.request.put(origin+'/api/account/tutorials',{data:{
      flowId:'character',sourceKey:'edition:'+initial.sourceVersionId,device,revision:59,status:'completed'}})
    assert.equal(result.status(),204)
  }
  const visit=async(tab,name)=>{
    await owner.goto(origin+'/char/'+hero+'?tab='+tab,{waitUntil:'domcontentloaded'})
    await owner.waitForSelector('canvas')
    await owner.waitForSelector('#dnd-loading',{state:'detached'})
    if(red || vampire){
      await waitForCanvasLabel(owner,{x:121,y:16,width:134,height:26},60)
      if(red && tab==='personality')await waitForCanvasLabel(owner,{x:26,y:214,width:142,height:22},35)
    }else{
      await waitForCanvasLabel(owner,{x:168,y:36,width:63,height:25},40)
    }
    await owner.waitForTimeout(850)
    await shot(owner,name)
  }
  const gate=Promise.withResolvers()
  await owner.route(actor,async route=>{
    await gate.promise
    await route.continue()
  },{times:1})
  const request=owner.waitForRequest(actor,{timeout:15000})
  const opening=visit(startTab,'before')
  try {
    await request
    await verifyUnknownSheet(owner)
    await shot(owner,'unknown')
  } finally { gate.resolve() }
  await opening
  assert.deepEqual(await read(),initial)
  if(red)await tap(owner,103,220)
  else if(vampire){
    await tap(owner,95,184)
    await tap(owner,121,448)
  }else {
    await waitForCanvasLabel(owner,{x:29,y:280,width:151,height:24},30)
    await tap(owner,92,276)
    await waitForCanvasLabel(owner,{x:16,y:733,width:167,height:29})
    await tap(owner,90,807)
  }
  await owner.keyboard.press('Control+KeyA')
  await owner.keyboard.insertText('Навигатор')
  await owner.waitForTimeout(450)
  if(!red)await waitForPrimaryAction(owner,vampire?280:315,vampire?519:886)
  await shot(owner,'edit')
  const saved=owner.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:10000})
  if(red)await tap(owner,69,281)
  else if(vampire)await tap(owner,280,519)
  else await tap(owner,315,886)
  const reply=await saved
  assert.ok(reply.ok())
  await waitForSavedSheet(owner,initial.userId,hero,initial.version+1,0)
  const expected=structuredClone(initial.data)
  if(red)expected.values.identity.handle='Навигатор'
  else if(vampire)expected.values.char_name='Навигатор'
  else expected.values.person_origin='Навигатор'
  assert.deepEqual((await read()).data,expected)
  const tabs=red?['base','skills','combat','inventory','cyberware','netrunning','roles']:vampire?['stats','abilities','advantages','personality','journal']:['stats','weapons','abilities','inventory','spells']
  for(const tab of tabs){
    await visit(tab,tab)
    const cached=await waitForSavedSheet(owner,initial.userId,hero,initial.version+1,0,{includeRaw:true})
    assert.deepEqual(JSON.parse(cached.raw).sheet.data,expected,'unexpected stored document after '+tab)
  }
  await visit(startTab,'reopened')
  assert.deepEqual((await read()).data,expected)
  assert.deepEqual(requests.filter(r=>!r.includes(' GET ')),['owner 200 PATCH /api/char/'+hero+'/data'])
  assert.equal((await reader.request.get(actor)).status(),401)
  assert.deepEqual(errors,[])
} finally {
  console.log(requests.slice(-10),errors)
  await browser.close()
}
