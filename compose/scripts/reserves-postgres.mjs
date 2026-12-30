import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,sessions}=await sessionFixture(origin,hero,'reserves')
try {
  const gm=await login('guest'),other=await login('guest'),player=await login('owner')
  const {uuid}=await json(await gm.request.post(sessions,{data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
  const room=sessions+'/'+uuid,board=room+'/encounter'
  const {chars}=await json(await player.request.get(origin+'/api/chars'))
  const charId=chars.find(c=>c.uuid===hero).id
  assert.equal((await player.request.post(room+'/join',{data:{charId,replaceExisting:false}})).status(),204)
  assert.equal((await player.request.get(board)).status(),403)
  const read=async()=>json(await other.request.get(board))
  const write=async(version,fields)=>json(await other.request.patch(board,{data:{
    baseVersion:version,mutationId:randomUUID(),
    patches:Object.entries(fields).map(([field,value])=>({op:'set',path:[field],value})),
  }}))
  const wolf={uid:'wolf',type:'npc',reserveTabId:'pack',position:'combat',initiative:17,tieBreak:1,
    override:{name:'Волк',hp:14},hpCurrent:10,hpTemp:3}
  await write((await read()).version,{combatants:[wolf],reserveTabs:[{id:'pack',name:'Стая'}]})
  const tutorial=await gm.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(tutorial.status(),204)
  const writes=()=>requests.filter(r=>r==='guest 200 PATCH /api/sessions/'+uuid+'/encounter').length
  const visit=async()=>{
    const ready=gm.waitForResponse(r=>r.url()===board&&r.ok(),{timeout:20000})
    await gm.goto(origin+'/sessions/'+uuid+'?view=combat',{waitUntil:'domcontentloaded'})
    await ready
    await gm.waitForSelector('canvas')
    await gm.waitForTimeout(1700)
    await tap(gm,140,270)
  }
  async function apply(input){
    const done=gm.waitForResponse(r=>r.url()===board&&r.request().method()==='PATCH',{timeout:8500})
    await input()
    const result=await done
    assert.ok(result.ok())
    await gm.waitForTimeout(680)
    return read()
  }
  await visit()
  await tap(gm,117,322)
  await shot(gm,'before')
  await tap(gm,254,324)
  await gm.keyboard.insertText('Лес')
  await shot(gm,'editing')
  const first=await apply(()=>gm.keyboard.press('Enter'))
  assert.deepEqual(first.data.reserveTabs,[{id:'pack',name:'Лес'}])
  await tap(gm,254,324)
  await gm.keyboard.insertText('Черновик')
  await write(first.version,{reserveTabs:[{id:'pack',name:'Холмы'}]})
  const refresh=await gm.waitForResponse(async r=>r.url()===board&&r.request().method()==='GET'&&r.ok()&&
    (await r.json()).data.reserveTabs[0]?.name==='Холмы',{timeout:15000})
  assert.equal((await refresh.json()).version,first.version+1)
  await gm.waitForTimeout(600)
  await shot(gm,'conflict')
  await gm.keyboard.press('Enter')
  await gm.waitForTimeout(520)
  assert.equal(writes(),1)
  assert.equal((await read()).data.reserveTabs[0].name,'Холмы')
  await gm.keyboard.press('Escape')
  await gm.waitForTimeout(820)
  await shot(gm,'after-escape')
  await tap(gm,300,326)
  await shot(gm,'delete')
  const removed=await apply(()=>tap(gm,319,885))
  assert.deepEqual(removed.data.reserveTabs,[])
  const restored=removed.data.combatants.find(row=>row.uid==='wolf')
  assert.equal(restored.reserveTabId,undefined)
  for(const key of ['hpCurrent','hpTemp','initiative','position'])assert.equal(restored[key],wolf[key])
  const created=await apply(()=>tap(gm,349,325))
  const tab=created.data.reserveTabs[0]
  assert.equal(tab.name,'Запас 2')
  await gm.keyboard.insertText('Север')
  await gm.waitForTimeout(450)
  await shot(gm,'draft')
  const named=await apply(async()=>{
    // The browser may add an intermediate keyboard stop. Leave the entire editor, including both buttons.
    assert.equal(writes(),3)
    for(let i=0;i<6 && writes()===3;i++){
      await gm.keyboard.press('Tab')
      await gm.waitForTimeout(380)
    }
  })
  assert.deepEqual(named.data.reserveTabs,[{id:tab.id,name:'Север'}])
  assert.equal(writes(),4)
  await gm.goto('about:blank')
  await visit()
  await shot(gm,'reopened')
  assert.equal((await read()).version,named.version)
  assert.equal(writes(),4)
  assert.deepEqual(errors,[])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
