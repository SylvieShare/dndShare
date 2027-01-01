import assert from 'node:assert/strict'
import {wizardFixture} from './wizard-fixture.mjs'
import {choiceFixture,wizardDraft} from './wizard-choices-smoke.mjs'

export function reviewChoices(data){
  wizardFixture(data)
  choiceFixture(data)
  for(const id of [4,10,12,13,14,16,17,18,19])if(!data.types.some(t=>t.id===id))
    data.types.push({id,name:'Раздел '+id,countItems:0,fields:[]})
  for(const row of data.items.filter(i=>[53,1053,1054].includes(i.id)))row.data.classes=[{id:51}]
  const spell=data.items.find(item=>item.id===1053)
  Object.assign(spell.data,{duration:'1 час',components:{v:true,s:true},
    description:'<p>Проверка заклинания. Свет освещает пространство вокруг предмета.</p>'})
  spell.nameEn='Light'
  data.items.find(item=>item.id===55).nameEn='Athlete'
}

export async function reviewPicks(page,origin,client,save,items,sizes){
  const path=origin+(client?'/#/':'/')+'chars/new'
  const race=items.find(i=>i.id===50)
  const charClass=items.find(i=>i.id===51)
  await page.goto(path)
  if(client)await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function restore(step){
    if(client)await wizardDraft(page,{version:'2014',editionId:1,step,name:'Мира',selected:{race:50,charClass:51}})
    else await page.evaluate(draft=>localStorage.setItem('dnd-create-wizard-v2',JSON.stringify(draft)),
      {flowVersion:4,version:'2014',step,name:'Мира',race,charClass})
    await page.reload()
    if(client)await page.waitForSelector('canvas')
    await page.waitForTimeout(2500)
  }
  const shot=(...args)=>captureWizardStage(page,save,sizes,...args)
  await restore(2)
  if(!client)await page.getByRole('button',{name:/Открыть «Свет»/}).first().scrollIntoViewIfNeeded({timeout:5000})
  await shot('dnd-spells','Мастер · выбор заклинаний')
  const before=client?await wizardDraft(page):null
  if(client)await page.mouse.click(327,592)
  else await page.getByRole('button',{name:/Открыть «Свет»/}).first().click({timeout:5000})
  await page.waitForTimeout(900)
  await shot('dnd-spell-preview','Мастер · описание заклинания')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  if(client)assert.deepEqual(await wizardDraft(page),before)
  await restore(1)
  if(!client)await page.getByText('Выбрать черту',{exact:true}).first().click({timeout:5000})
  await page.waitForTimeout(900)
  await shot('dnd-feats','Мастер · выбор черты')
}

export async function captureWizardStage(page,save,sizes,key,title){
  for(const [width,height] of sizes){
    await page.setViewportSize({width,height})
    await page.waitForTimeout(700)
    await save(page,key,title)
  }
  await page.setViewportSize({width:390,height:915})
  await page.waitForTimeout(650)
}
