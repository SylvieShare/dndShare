import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import fs from 'node:fs'
import {serveFrozenVue} from './wizard-result-vue.mjs'
import {redRollRecovery} from './prior-red-roll.mjs'

const [origin,hero]=process.argv.slice(2)
const unsent=process.env.DND_TEST_RED_DELIVERY==='unsent'
const {browser,errors,login,shot,actor}=await sessionFixture(origin,hero,unsent?'prior-red-unsent':'prior-red')
async function lostVueRoll(context){
  const guide=await context.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'character',sourceKey:'edition:3',device:'desktop',revision:59,status:'completed'}})
  assert.equal(guide.status(),204)
  const vue=await context.newPage()
  const accepted=Promise.withResolvers()
  await vue.setViewportSize({width:1280,height:940})
  await serveFrozenVue(vue,origin,fs.realpathSync(process.env.DND_TEST_VUE_DIST))
  await vue.route(actor+'/red-roll',async route=>{
    try{
      if(unsent){accepted.resolve([route.request().postDataJSON(),null]);return}
      const response=await route.fetch()
      assert.equal(response.status(),200)
      accepted.resolve([route.request().postDataJSON(),await response.json()])
    }catch(error){accepted.reject(error)}
    finally{await route.abort('failed')}
  })
  try{
    await vue.goto(actor.replace('/api/','/'))
    await vue.getByText('Инициатива',{exact:true}).first().click({timeout:18000})
    const dialog=vue.locator('.red-panel').filter({has:vue.locator('h2',{hasText:'Инициатива'})})
    const luck=dialog.locator('input').last()
    await luck.fill('1',{timeout:6000})
    await luck.press('Tab')
    await shot(vue,'vue-initiative')
    await dialog.getByText('Бросить',{exact:true}).click({timeout:6000})
    const result=await Promise.race([accepted.promise,vue.waitForTimeout(10000).then(()=>{throw Error('Missing Vue request')})])
    await vue.waitForTimeout(500)
    await shot(vue,'vue-lost')
    return result
  }catch(error){
    await shot(vue,'vue-error')
    throw error
  }finally{await vue.close()}
}

try{
  const page=await login('owner')
  const before=await json(await page.request.get(actor))
  const packet={actionId:'63000000-0000-4000-8000-000000000002',version:before.version,
    kind:'initiative',title:'Инициатива',sessionUuid:'62000000-0000-4000-8000-000000000010',luck:1}
  // Drop the Vue request before delivery or lose its response after commit.
  const fromVue=!!process.env.DND_TEST_VUE_DIST
  const [original,receipt]=fromVue?await lostVueRoll(page.context()):
    [packet,unsent?null:await json(await page.request.post(actor+'/red-roll',{data:packet}))]
  assert.equal(original.sessionUuid,packet.sessionUuid)
  assert.equal(original.kind,'initiative')
  if(fromVue)console.log(unsent?'Real Vue request dropped before delivery':'Real Vue request committed with response dropped')
  if(unsent)assert.deepEqual(await json(await page.request.get(actor)),before)
  else {
    assert.equal(receipt.roll.luckSpent,1)
    assert.equal(receipt.version,before.version+1)
  }
  const ready=page.waitForResponse(r=>r.url()===origin+'/api/user/checkAuth' && r.ok())
  await page.goto(origin+'/account')
  await ready
  await page.waitForSelector('canvas')
  await page.waitForSelector('#dnd-loading',{state:'detached'})
  await page.waitForTimeout(1700)
  const received=await redRollRecovery(page,origin+'/',label=>shot(page,label),hero,original,receipt,fromVue)
  const after=await json(await page.request.get(actor))
  assert.equal(received.roll.luckSpent,1)
  assert.equal(received.version,before.version+1)
  assert.equal(after.version,received.version)
  assert.equal(after.data.values.luck.current,5)
  assert.deepEqual(errors,[])
  console.log('Verified recovery of the original RED receipt with one luck spent')
}finally{
  await browser.close()
}
