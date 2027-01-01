import assert from 'node:assert/strict'
import {redFixture} from './red-fixture.mjs'
import {captureWizardStage} from './wizard-picks-review.mjs'
import {wizardRecord} from './wizard-choices-smoke.mjs'

const key='account:7:red-wizard:4'
const story={culture:'Северное побережье',personality:'Спокойная',goal:'Открыть мастерскую'}
const seed={role:'solo',name:'Тень',method:'complete',home:'Доковый район',language:'Испанский',
  roleLife:{enemy:'Дозор'},life:story,stats:{INT:7,BODY:5},
  cart:[{key:'gear-anti-smog-breathing-mask',count:1,pool:'general',location:''}]}

export async function reviewRedBuild(page,origin,client,save,sizes){
  const items=redFixture()
  await page.route(origin+'/api/cyberpunk-red/catalogue',route=>route.fulfill({json:{items}}))
  const url=origin+(client?'/#/':'/')+'chars/new?system=cyberpunk-red'
  await page.goto(url)
  if(client)await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function restore(step,method='complete'){
    const stepKey=['role','lifepath','method','stats'][step]
    if(client)await wizardRecord(page,key,{...seed,step,method,stats:{}})
    else await page.evaluate(({stepKey,method,seed})=>localStorage.setItem('dndshare.red-create.v1',JSON.stringify({
      draft:{schemaVersion:2,role:seed.role,method,name:seed.name,nativeLanguage:seed.language,homeArea:seed.home,
        lifepath:seed.life,roleLifepath:seed.roleLife,cart:seed.cart},stepKey
    })),{stepKey,method,seed})
    await page.reload()
    if(client)await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    if(client){
      const restored=await wizardRecord(page,key)
      assert.equal(restored.step,step)
      assert.equal(restored.method,method)
      assert.deepEqual(restored.life,story)
    }
  }
  const shot=(...args)=>captureWizardStage(page,save,sizes,...args)
  await restore(0)
  await shot('red-roles','RED · список ролей')
  if(client)await page.mouse.click(147,554)
  else await page.getByText('Соло',{exact:true}).filter({visible:true}).last().click({timeout:5000})
  await page.waitForTimeout(750)
  await shot('red-role-detail','RED · Соло')
  await restore(1)
  await shot('red-life-filled','RED · заполненный жизненный путь')
  await restore(2)
  await shot('red-modes','RED · выбор метода')
  for(const [method,label] of [['streetrat','Уличная крыса'],['edgerunner','Эджраннер'],['complete','Полный пакет']]){
    await restore(3,method)
    await shot('red-attributes-'+method,'RED · '+label)
  }
}

export async function redRoleSwitch(page,tap,shot){
  await wizardRecord(page,key,{...seed,step:0})
  const reload=async()=>{
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
  }
  await reload()
  const before=await wizardRecord(page,key)
  await tap(144,340)
  await shot('change-role')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(480)
  assert.deepEqual(await wizardRecord(page,key),before)
  await tap(144,340)
  await tap(285,519)
  const changed=await wizardRecord(page,key)
  assert.equal(changed.role,'rockerboy')
  assert.deepEqual(changed.cart,seed.cart)
  assert.deepEqual(changed.stats,seed.stats)
  assert.deepEqual(changed.life,story)
  assert.deepEqual(changed.roleLife,{})
  await reload()
  await tap(147,554)
  await tap(285,519)
  const returned=await wizardRecord(page,key)
  for(const field of ['role','roleLife','life','name','stats','cart','language','home'])
    assert.deepEqual(returned[field],seed[field],field)
  assert.equal(returned.inactiveRoleLife,undefined)
}
