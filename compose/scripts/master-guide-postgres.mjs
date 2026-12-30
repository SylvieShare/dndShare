import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {primary} from './guide-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,login,sessions,shot,tap,errors,requests}=await sessionFixture(origin,hero,'master-guide')
const endpoint=origin+'/api/account/tutorials'
try {
  const page=await login('guest')
  const {uuid}=await json(await page.request.post(sessions,{data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
  for(const [device,width] of [['mobile',390],['desktop',1360]]){
    await page.setViewportSize({width,height:915})
    async function open(){
      await page.goto('about:blank')
      const received=page.waitForResponse(r=>r.request().method()==='GET' && r.url()===endpoint,{timeout:15000})
      await page.goto(origin+'/#/sessions/'+uuid+'?view=story')
      assert.equal((await received).status(),200)
      await page.waitForTimeout(1400)
    }
    await open()
    await shot(page,device+'-open')
    const button=await primary(page)
    assert.ok(button && button.y>750 && button.x>width/2)
    // The purple player tab on desktop stays selected after dismissal.
    // Probe only the footer where the actual tour action was just detected.
    const footer={x:button.x-40,y:button.y-8,width:80,height:38}
    const saved=page.waitForResponse(r=>r.request().method()==='PUT' && r.url()===endpoint,{timeout:6000})
    await tap(page,button.x-6,button.y-(device==='mobile'?150:118))
    const result=await saved
    assert.equal(result.status(),204)
    const submitted=result.request().postDataJSON()
    assert.deepEqual(submitted,{flowId:'session-dm',device,sourceKey:'source:1',revision:59,status:'dismissed'})
    await shot(page,device+'-closed')
    assert.equal(await primary(page,footer),null)
    await open()
    await shot(page,device+'-return')
    assert.equal(await primary(page,footer),null)
    const {tutorials}=await json(await page.request.get(endpoint))
    assert.equal(tutorials.filter(entry=>Object.entries(submitted).every(([k,v])=>entry[k]===v)).length,1)
  }
  assert.deepEqual(errors,[])
  assert.equal(requests.filter(row=>row.endsWith('PUT /api/account/tutorials')).length,2)
} finally {await browser.close()}
