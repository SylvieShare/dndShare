import assert from 'node:assert/strict'
import {configureConditionBooks} from './fixture-stat.mjs'
import {waitForMaterialCost} from './spell-components-smoke.mjs'

export function reviewCharacter(data) {
  const values = data.hero.data.values
  configureConditionBooks(data)
  values.STR.value.base = 10
  data.types.push({id:15,name:"Эффекты",fields:[],countItems:data.items.filter(item=>item.typeId===15).length})
  values.prof_bonus = {v:2}
  data.relic.data.values.weapon=[]
  data.types.push({id:1,name:'Оружие',fields:[
    {key:'attacks',type:'object_array',fields:[{key:'type',name:'Тип урона',type:'suggest',suggestTypeId:12}]},
    {key:'tags',name:'Свойства',type:'suggest_array',suggest_id:14,suggestTypeId:14,filter:true},
    {key:'combat',name:'Бой',type:'object',fields:[{key:'reach',name:'Дистанция',type:'int',filter:true,filter_values:[5,10]}]},
  ]})
  data.types.push({id:19,name:'Магические предметы',fields:[]})
  values.weapon = [
    {uid:'blade',item_id:232,magic_item_id:233,proficient:true,params:{magic:{bonus_transfer:0}}},
    {uid:'spear',item_id:1448,magic_item_id:284,proficient:true,params:{magic:{remaining:2}}},
  ]
  data.reviewSuggests = {
    12:[{id:1,typeId:12,value:'Рубящий',color:'#f29570'},{id:9,typeId:12,value:'Электричество',color:'#78adff'}],
    14:[{id:6,typeId:14,value:'Универсальное',desc:'Урон зависит от хвата.'}],
    15:['Атлетика','Акробатика','Скрытность','Ловкость рук','Магия','История','Расследование','Природа',
        'Религия','Уход за животными','Проницательность','Медицина','Восприятие','Выживание',
        'Обман','Запугивание','Выступление','Убеждение'].map((value,i)=>({id:i+1,value,typeId:15})),
    16:['Сила','Ловкость','Телосложение','Интеллект','Мудрость','Харизма'].map((value,i)=>({id:i+1,value,typeId:16})),
  }
  const book = values.spells.tabs[0]
  book.mode = 'prepared'
  book.spells[1].prepared = true
  const cantrip = data.items.find(item => item.id === 53)
  Object.assign(cantrip.data, {lvl:0,time:{kind:'action'},range:{kind:'ranged',distance:30},
    duration:'1 минута',components:{v:true,s:true}})
  Object.assign(data.spark.data,{time:{kind:'action'},range:{kind:'ranged',distance:120},
    duration:'1 раунд',components:{v:true,s:true,m:'Серебряная нить стоимостью 5 зм'}})
  Object.assign(data.spark.data.damage,{scaling:'slot',addon:[{dice_id:'d6',count:1}]})
  data.items.push({...data.spark,id:9101,name:'Исцеляющее слово',nameEn:'Healing Word',
    data:{lvl:1,time:{kind:'bonus_action'},range:{kind:'ranged',distance:60},components:{v:true},
      heal:{dices:[{count:1,dice_id:'d4'}],add_mod:true}}})
  book.spells.push({key:'healing',id:9101})
  const blade = data.items.find(item => item.id === 232)
  blade.name = 'Длинный меч'
  blade.nameEn = 'Longsword'
  blade.data = {combat:{reach:5},attacks:[{count:1,dice_id:'d8',type:1}],universe_attacks:[{count:1,dice_id:'d10',type:1}],tags:[6]}
  data.items.find(item => item.id === 233).name = 'Светоч последнего хранителя серебряных врат'
  data.items.push(
    {...blade,id:1448,name:'Копьё',nameEn:'Spear',data:{combat:{reach:10},attacks:[{count:1,dice_id:'d6',type:1}],range_min:30,range_max:120}},
    {...blade,id:284,name:'Копьё молнии',typeId:19,data:{weapon:{base_item_id:1448},attunement:'none',
      max_use:2,weapon_uses:[{key:'lightning',title:'Метнуть молнией',attack_mode:'thrown',resource_cost:1,
        steps:[{key:'line',title:'Урон по линии',kind:'damage',dice_count:4,dice:'d6',damage_type:9,
          save:{ability:2,dc:13,half:true},area:{shape:'line',length_ft:120,width_ft:5}}]}]}})
}

// Hold the same pointer gesture while taking each frame. Wall-clock screenshots
// during a running animation otherwise depend on the speed of the workstation.
export async function swipeFrames(page, save, warnings) {
  const {width,height} = page.viewportSize()
  const desktop=width===1440
  const route=()=>new URL(page.url())
  const compose=route().hash.startsWith('#/')
  const tab=()=>new URLSearchParams(compose?route().hash.split('?')[1]:route().search).get('tab')
  const initial=tab()
  const label=desktop?'Десктоп · вкладки':'Свайп'
  // Exclude the animated health gem, dice shortcut and live notification badge.
  const body=()=>page.screenshot({clip:{x:12,y:265,width:width-24,height:Math.min(height-300,265)}})
  const before=desktop?null:await body()
  let held
  const start=desktop ? .62 : .87
  const step=desktop ? .021 : .065
  const session = await page.context().newCDPSession(page)
  const touch = (type,x) => session.send('Input.dispatchTouchEvent',{
    type,touchPoints:type==='touchEnd'?[]:[{x:Math.round(width*x),y:Math.round(height*.53)}],
  })
  await save(page,'swipe-start',label+' · начало',warnings)
  await touch('touchStart',start)
  try {
    for(let n=1;n<=12;n++){
      await touch('touchMove',start-n*step)
      await page.waitForTimeout(22)
      if(n===7){
        await save(page,'swipe-mid',desktop?'Десктоп · горизонтальный жест':'Свайп · середина',warnings)
        if(!desktop)held=await body()
      }
    }
  } finally {await touch('touchEnd',0);await session.detach()}
  await page.waitForTimeout(780)
  if(desktop){
    assert.equal(tab(),initial,'A desktop drag must not switch the active tab')
    await page.mouse.click(compose?590:675,compose?103:132)
    await page.waitForTimeout(780)
  }else{
    assert.ok(!held.equals(before) && !held.equals(await body()),'Missing intermediate page at '+width)
  }
  assert.equal(tab(),desktop?'spells':'weapons','Unexpected tab at '+width+' in '+page.url())
  await save(page,'swipe-end',desktop?'Десктоп · клик по магии':'Свайп · конец',warnings)
}

// The Compose client renders to a canvas. Probe the compact and wide layouts
// separately, and fail if the click leaves the sheet unchanged.
export async function openSheetControl(page,key,client){
  const {width,height}=page.viewportSize()
  const desktop=width>=1200
  if(key==='spell-components'){
    await page.getByRole('button',{name:/^Компоненты заклинания:.*М$/}).click({force:!!client,timeout:8000})
    await waitForMaterialCost(page)
    await page.waitForTimeout(300)
    return
  }
  if (key.startsWith('pick-')) {
    const before=await page.screenshot({clip:{x:width/2-145,y:160,width:290,height:180}})
    if (client) await page.getByRole('button',{name:'Добавить оружие',exact:true}).click({timeout:8000,force:true})
    else await page.getByText('Добавить оружие',{exact:true}).filter({visible:true}).first().click({timeout:5000})
    await page.waitForTimeout(1050)
    const list=()=>page.screenshot({clip:{x:width/2-145,y:160,width:290,height:180}})
    const opened=await list()
    assert(!opened.equals(before),'Weapon picker did not open at '+width)
    if(client)assert.equal(new URLSearchParams(page.url().split('?')[1]).get('tab'),'weapons')
    if (key !== 'pick-weapon') {
      const filter=key==='pick-filter'
      if(client && filter) await page.getByRole('checkbox',{name:'Фильтры',exact:true}).click({timeout:8000,force:true})
      else if(client) await page.mouse.click(width/2,217)
      else await (filter ? page.locator('.col-filter-btn') : page.getByText('Длинный меч',{exact:true}))
        .filter({visible:true}).first().click({timeout:4000})
      await page.waitForTimeout(950)
      if(client)assert(!(await list()).equals(opened),'Unchanged picker at '+width+' '+key)
    }
    return
  }
  const metric=index=>desktop?[518+index*80,31]:[Math.round((index+0.5)*Math.min(87,width/6)),105]
  const controls={
    'sheet-health':[desktop?[377,48]:[width>=600?240:180,48],'button[aria-label^="Здоровье"]'],
    'sheet-speed':[metric(1),'button[aria-label="Скорость"]'],
    'sheet-initiative':[metric(2),'button[aria-label="Инициатива"]'],
    'sheet-proficiency':[metric(3),'button[aria-label="Мастерство"]'],
    'sheet-dice':[metric(4),'button[aria-label="Кубики персонажа"]'],
    'sheet-states':[metric(5),'button[aria-label="Добавить состояние"]'],
    'sheet-armor':[metric(0),'button[aria-label^="КД"]'],
    'sheet-roll':[desktop?[370,175]:[width>=600?width/2-50:width-54,305],'.skill-chip[aria-label^="Атлетика"]'],
  }
  if(!Object.hasOwn(controls,key))return
  const [[x,y],selector]=controls[key]
  const clip={x:10,y:215,width:width-20,height:height-249}
  const body=()=>page.screenshot({clip,scale:'css'})
  const before=await body()
  if(client)await page.mouse.click(x,y,{delay:50})
  else await page.locator(selector).filter({visible:true}).first().click({timeout:3800})
  await page.waitForTimeout(900)
  if(before.equals(await body()))throw Error('Control did not open: '+key+' at '+width+' client '+client)
}
