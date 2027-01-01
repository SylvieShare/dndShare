import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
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

export function redShopTypes(data){
  const rules=JSON.parse(readFileSync(new URL('../../internal/cyberpunkred/core.json',import.meta.url)))
  data.types.push(...Object.keys(rules.groups).sort().map((key,i)=>({id:20000+i,name:rules.groups[key],fields:[],sourceId:3})))
}

export const redBasket=['cyberware-neural-link','cyberware-interface-plugs','clothing-asia-pop-bottoms']
    .map((key,i)=>({key,count:1,pool:i===2?'fashion':'general',location:''}))

export async function reviewRedDraft(page,origin,client,save,sizes,selected){
  const matrix=JSON.parse(readFileSync(new URL('../rules/build/test-red/finish-matrix.json',import.meta.url)))
  const items=redFixture()
  await page.route(origin+'/api/cyberpunk-red/catalogue',route=>route.fulfill({json:{items}}))
  const url=origin+(client?'/#/':'/')+'chars/new?system=cyberpunk-red'
  await page.goto(url)
  if(client)await page.waitForSelector('canvas')
  await page.waitForTimeout(1500)
  async function restore(step,method,customCart=null){
    const row=matrix.find(r=>r.draft.role==='solo'&&r.draft.method===method)
    const draft={...row.draft,step,cart:customCart??row.draft.cart}
    if(client)await wizardRecord(page,key,draft)
    else await page.evaluate(({d,v,stepKey})=>{
      localStorage.setItem('dndshare.red-create.v1',JSON.stringify({stepKey,draft:{
        schemaVersion:2,role:d.role,method:d.method,name:d.name,homeArea:d.home,nativeLanguage:d.language,
        lifepath:d.life,roleLifepath:d.roleLife,stats:v.stats,statRolls:d.rolls,skills:v.skills,
        roleChoices:d.roleChoices??{},kitChoices:d.kit,specializations:d.specializations,
        cart:d.cart.map((line,i)=>({...line,uid:'item-'+i})),
      }}))
    },{d:draft,v:row.full.values,stepKey:step===4?'skills':step===5?'equipment':'finish'})
    await page.reload()
    if(client)await page.waitForSelector('canvas')
    await page.waitForTimeout(2100)
    if(client){
      const restored=await wizardRecord(page,key)
      assert.equal(restored.step,step)
      assert.deepEqual(restored.cart,draft.cart)
    }else{
      await page.getByText(step===4?/Очки навыков/:step===5?/Начальное богатство/:/Готовность персонажа/).filter({visible:true}).first().waitFor({timeout:5000})
    }
  }
  const shot=(...args)=>captureWizardStage(page,save,sizes,...args)
  if(selected.includes('red-ready')){
    await restore(6,'complete',redBasket)
    await shot('red-ready-sheet','RED · готовность персонажа')
    if(client){
      await page.mouse.click(203,881)
      await page.waitForURL(origin+'/#/chars/preview',{timeout:7500})
    }else{
      await page.getByRole('button',{name:'Предпросмотр листа'}).click({timeout:5000})
      await page.getByText('Инициатива',{exact:true}).first().waitFor({timeout:5000})
    }
    await page.waitForTimeout(800)
    await shot('red-preview-sheet','RED · предпросмотр листа')
  }
  if(!selected.includes('red-spending'))return
  for(const [method,title] of [['streetrat','Уличная крыса'],['edgerunner','Эджраннер'],['complete','Полный пакет']]){
    await restore(4,method)
    await shot('red-ranks-'+method,'Навыки · '+title)
  }
  await restore(5,'streetrat')
  await shot('red-kit','RED · комплект роли')
  await restore(5,'complete',redBasket)
  await shot('red-budgets','RED · покупки из двух бюджетов')
  await restore(5,'complete',redBasket.slice(1))
  await shot('red-missing-base','RED · нет основы для импланта')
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
