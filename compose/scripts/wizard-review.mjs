import {redFixture} from './red-fixture.mjs'
import {wizardFlow} from './wizard-flow-smoke.mjs'

export const wizardScenes={
  'v20-empty':'V20 · создание','v20-named':'V20 · перед созданием',
  'red-ready-sheet':'RED · готовность персонажа','red-preview-sheet':'RED · предпросмотр листа',
  'red-ranks-streetrat':'Навыки · Уличная крыса','red-ranks-edgerunner':'Навыки · Эджраннер',
  'red-ranks-complete':'Навыки · Полный пакет','red-kit':'RED · комплект роли',
  'red-budgets':'RED · покупки из двух бюджетов','red-missing-base':'RED · нет основы для импланта',
  'red-roles':'RED · список ролей','red-role-detail':'RED · Соло','red-life-filled':'RED · заполненный жизненный путь',
  'red-modes':'RED · выбор метода','red-attributes-streetrat':'RED · Уличная крыса',
  'red-attributes-edgerunner':'RED · Эджраннер','red-attributes-complete':'RED · Полный пакет',
  'profile-identity-2014':'Личность · 2014','profile-identity-2024':'Личность · 2024',
  'profile-preview-2014':'Предпросмотр · 2014','profile-preview-2024':'Предпросмотр · 2024',
  'profile-bonuses-2024':'Прибавки предыстории · 2024',
  'profile-stats-2014':'Характеристики · 2014','profile-stats-2024':'Характеристики · 2024',
  'profile-shop-2014':'Магазин · 2014','profile-shop-2024':'Магазин · 2024',
  'profile-equipment-2014':'Начальный комплект · 2014','profile-equipment-2024':'Начальный комплект · 2024',
  'profile-background-2014':'Предыстория · 2014','profile-background-2024':'Предыстория · 2024',
  'profile-origin-2014':'Происхождение · 2014','profile-class-2014':'Класс · 2014',
  'profile-origin-2024':'Происхождение · 2024','profile-class-2024':'Класс · 2024',
  'dnd-spells':'Мастер · выбор заклинаний','dnd-spell-preview':'Мастер · описание заклинания',
  'dnd-feats':'Мастер · выбор черты',
  'dnd-start':'D&D · Версия','dnd-origin':'D&D · Происхождение','dnd-class':'D&D · Класс',
  'dnd-equipment':'D&D · Снаряжение','dnd-background':'D&D · Предыстория',
  'dnd-stats':'D&D · Характеристики','dnd-shop':'D&D · Магазин','dnd-final':'D&D · Личность',
  'red-start':'RED · Роль','red-life':'RED · Жизненный путь','red-method':'RED · Способ создания',
  'red-stats':'RED · Характеристики','red-rolled':'RED · Бросок','red-skills':'RED · Навыки',
  'red-shop':'RED · Магазин','red-final':'RED · Завершение',
}

// Start on a phone, resize the same selection and return before interacting.
export async function wizardReview(page,origin,client,red,save,requests) {
  if(client){
    await wizardFlow(page,origin+'/',async (name,delay)=>{
      const key=name.replace(/^flow-/,'').replace(/-(834|1440)$/,'')
      if(!wizardScenes[key])return
      await page.waitForTimeout(delay)
      await save(page,key,wizardScenes[key])
    },requests,{red})
    return
  }
  if(red){
    const items=redFixture()
    await page.route(origin+'/api/cyberpunk-red/catalogue',r=>r.fulfill({json:{items}}))
  }
  await page.goto(origin+'/chars/new'+(red?'?system=cyberpunk-red':''))
  await page.waitForTimeout(1400)
  async function shot(label){
    const key=(red?'red-':'dnd-')+label
    for(const [width,height] of [[390,915],[834,1100],[1440,980]]){
      await page.setViewportSize({width,height})
      await page.waitForTimeout(550)
      await save(page,key,wizardScenes[key])
    }
    await page.setViewportSize({width:390,height:915})
    await page.waitForTimeout(480)
  }
  async function pick(text){
    await page.getByText(text,{exact:true}).filter({visible:true}).last().click({timeout:5500})
    await page.waitForTimeout(500)
  }
  const next=()=>pick('Далее')
  await shot('start')
  if(red){
    await pick('Рокер')
    await pick('Изменить')
    await next()
    await shot('life')
    await next()
    await shot('method')
    await pick('Уличная крыса')
    if(await page.getByText('Изменить',{exact:true}).isVisible())await pick('Изменить')
    await next()
    await shot('stats')
    await page.getByRole('button',{name:/Бросить/}).first().click({timeout:5000})
    await shot('rolled')
    await next()
    await shot('skills')
  }else{
    await next()
    await shot('origin')
    await pick('Полуэльф')
    await next()
    await shot('class')
    await pick('Бард')
    await shot('equipment')
    await pick('Закупиться потом в магазине')
    await next()
    await shot('background')
    await pick('Артист')
    await next()
    await shot('stats')
    await pick('Быстрая сборка')
  }
  await next()
  await shot('shop')
  if(!red)await page.getByRole('button',{name:'Добавить Учебный клинок',exact:true}).click({timeout:5000})
  await next()
  // Match the final stage of wizardFlow instead of comparing an empty Vue form.
  const name=red?'Nova':'Elara'
  const field=red?page.getByRole('textbox').first():page.getByPlaceholder('Как зовут героя?')
  await field.fill(name,{timeout:5000})
  await page.waitForTimeout(500)
  if(await field.inputValue()!==name)throw Error('Wizard name was not retained')
  await shot('final')
}
