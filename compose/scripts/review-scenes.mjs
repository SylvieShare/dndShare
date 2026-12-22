import assert from 'node:assert/strict'

export function reviewCharacter(data) {
  const values = data.hero.data.values
  values.STR.value.base = 10
  values.prof_bonus = {v:2}
  data.types.push({id:1,name:'Оружие',fields:[{key:'tags',type:'suggest_array',suggest_id:14}]})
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
  blade.data = {attacks:[{count:1,dice_id:'d8',type:1}],universe_attacks:[{count:1,dice_id:'d10',type:1}],tags:[6]}
  data.items.find(item => item.id === 233).name = 'Светоч последнего хранителя серебряных врат'
  data.items.push(
    {...blade,id:1448,name:'Копьё',data:{attacks:[{count:1,dice_id:'d6',type:1}],range_min:30,range_max:120}},
    {...blade,id:284,name:'Копьё молнии',typeId:19,data:{weapon:{base_item_id:1448},attunement:'none',
      max_use:2,weapon_uses:[{key:'lightning',title:'Метнуть молнией',attack_mode:'thrown',resource_cost:1,
        steps:[{key:'line',title:'Урон по линии',kind:'damage',dice_count:4,dice:'d6',damage_type:9,
          save:{ability:2,dc:13,half:true},area:{shape:'line',length_ft:120,width_ft:5}}]}]}})
}

// Hold the same pointer gesture while taking each frame. Wall-clock screenshots
// during a running animation otherwise depend on the speed of the workstation.
export async function swipeFrames(page, save, warnings) {
  const {width,height} = page.viewportSize()
  assert.ok(width < 600, 'Use a phone viewport for the swipe')
  const session = await page.context().newCDPSession(page)
  const touch = (type,x) => session.send('Input.dispatchTouchEvent',{
    type,touchPoints:type==='touchEnd'?[]:[{x:Math.round(width*x),y:Math.round(height*.53)}],
  })
  await save(page,'swipe-start','Свайп · начало',warnings)
  await touch('touchStart',.87)
  try {
    for(let n=1;n<=12;n++){
      await touch('touchMove',.87-n*.065)
      await page.waitForTimeout(22)
      if(n===7)await save(page,'swipe-mid','Свайп · середина',warnings)
    }
  } finally {await touch('touchEnd',0);await session.detach()}
  await page.waitForTimeout(780)
  await save(page,'swipe-end','Свайп · конец',warnings)
}
