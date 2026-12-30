import assert from 'node:assert/strict'
import path from 'node:path'
import {json} from './postgres-session.mjs'
import {readVueQueue} from '../../scripts/release/switch-prior.mjs'
import {recoverySmoke} from './recovery-smoke.mjs'

// A real session membership is the only permission that changes. The sheet stays public.
export async function priorCommand(browser,origin,hero,output,requests,select,lostReply){
  assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
  const gm=await browser.newContext({locale:'ru-RU',viewport:{width:1360,height:940}})
  const player=await browser.newContext()
  const api=origin+'/api'
  const actor=api+'/char/'+hero
  const endpoint=actor+'/data'
  const count=()=>requests.filter(r=>r==='PATCH /char/'+hero+'/data').length
  try {
    await gm.route(/^https:/,route=>route.abort())
    for(const [context,role] of [[gm,'guest'],[player,'owner']]){
      await json(await context.request.post(api+'/user/auth',{data:{login:'release-'+role,password:'local-'+role+'-pass'}}))
    }
    const {user}=await json(await gm.request.get(api+'/user/checkAuth'))
    const guide=await gm.request.put(api+'/account/tutorials',{data:{
      flowId:'session-dm',sourceKey:'source:1',device:'desktop',revision:59,status:'completed'}})
    assert.equal(guide.status(),204)
    const {uuid}=await json(await gm.request.post(api+'/sessions',{data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
    const {chars}=await json(await player.request.get(api+'/chars'))
    const charId=chars.find(item=>item.uuid===hero).id
    const session=api+'/sessions/'+uuid
    const join=async()=>assert.equal((await player.request.post(session+'/join',{data:{charId,replaceExisting:false}})).status(),204)
    await join()
    const before=await json(await gm.request.get(actor))
    assert.notEqual(before.userId,user.id)
    assert.equal(before.publicVisible,true)
    select('split')
    const vue=await gm.newPage()
    const packets=[]
    await vue.route(endpoint,async route=>{
      packets.push(route.request().postDataJSON())
      if(lostReply && packets.length===1)assert.ok((await route.fetch()).ok())
      await route.abort('failed')
    })
    await vue.goto(origin+'/sessions/'+uuid+'?view=story')
    await vue.getByLabel(/Здоровье: 21 из/).first().click({timeout:15000})
    for(const name of ['4','Лечение'])await vue.getByRole('button',{name,exact:true}).last().click({timeout:6000})
    await vue.waitForTimeout(1700)
    assert.ok(packets.length)
    await vue.goto('about:blank')
    await vue.waitForTimeout(300)
    await vue.close()
    for(const packet of packets)assert.deepEqual(packet,packets[0])
    assert.equal(count(),Number(lostReply))
    assert.equal((await player.request.delete(session+'/leave')).status(),204)
    assert.equal((await gm.request.get(actor)).status(),200)
    select('standalone')
    const page=await gm.newPage()
    await page.setViewportSize({width:390,height:915})
    await page.goto(origin+'/#/account')
    await page.waitForSelector('canvas')
    const entry=await readVueQueue(page,'journal:dndshare.document-pending.v1.character-command:'+user.id+':'+hero)
    assert.deepEqual(JSON.parse(entry.record).flight.packet,packets[0])
    await page.waitForTimeout(1550)
    await page.mouse.click(350,112)
    await page.waitForTimeout(900)
    const denied=page.waitForResponse(r=>r.url()===actor+'/history?before=1',{timeout:8000})
    await page.mouse.click(260,215)
    assert.equal((await denied).status(),401)
    await page.waitForTimeout(900)
    await page.screenshot({path:path.join(output,'denied.png')})
    assert.equal(count(),Number(lostReply))
    assert.equal((await json(await gm.request.get(api+'/user/checkAuth'))).user.id,user.id)
    await join()
    await page.reload()
    await recoverySmoke(page,origin+'/',async(name,delay=750)=>{
      await page.waitForTimeout(delay)
      await page.screenshot({path:path.join(output,name+'.png')})
    },requests,{onAccount:true,...entry,hero,lostReply})
    const after=await json(await player.request.get(actor))
    assert.equal(after.data.values.hp.current,25)
    assert.equal(after.version,before.version+1)
    assert.equal(count(),1)
  } catch(error) {
    for(const tab of gm.pages())if(!tab.isClosed())await tab.screenshot({path:path.join(output,'failure.png')}).catch(()=>{})
    throw error
  } finally {await gm.close();await player.close()}
}
