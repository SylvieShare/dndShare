import fs from 'node:fs'
import {createHash} from 'node:crypto'

// Each browser scenario starts with a fresh object graph. Do not retain
// command receipts, images or player data across fixtureApi instances.
export function fixtureData(thumbnail) {
  const context = {sourceId:1,sourceName:'DND5e',version:'2014',sourceVersionId:1}
  const user = {id:7,login:'Мастер',roles:['ADMIN'],hasCharacters:true,gameContext:context}
  const sources = [{id:1,name:'DND5e',versions:[{id:1,sourceId:1,version:'2014'},{id:2,sourceId:1,version:'2024'}]},
    {id:2,name:'Vampire: TM',versions:[{id:3,sourceId:2,version:'V20'}]},
    {id:3,name:'Cyberpunk',versions:[{id:4,sourceId:3,version:'RED'}]}]
  const types = [[8,'Расы'],[9,'Классы'],[11,'Предыстории'],[5,'Заклинания'],[3,'Расовые способности'],[7,'Черты']].map(([id,name])=>({id,name,countItems:1}))
  const items = ['Полуэльф','Бард','Артист','Волшебная рука','Тёмное зрение','Наблюдательный'].map((name,i)=>({
    id:50+i,typeId:types[i].id,name,nameEn:['Half-Elf','Bard','Entertainer','Mage Hand','Darkvision','Observant'][i],
    changedAt:'2026-01-01',data:{desc:'<p>Запись из локальной тестовой партии.</p>',hit_die:8,level:1},
    contentSources:[{id:1,name:'Книга игрока',code:'PHB'}],compatibility:[{sourceVersionId:1,status:'native'}]
  }))
  types[1].fields = [
    {key:'hit_die',type:'dice',name:'Кость хитов'},
    {key:'group',type:'object',name:'Особенности',fields:[
      {key:'grants',type:'item_array',name:'Способность'},
      {key:'language',type:'suggest',suggest_id:1,name:'Язык'}
    ]},
    {key:'desc',type:'description',name:'Описание'}
  ]
  items[1].data={hit_die:'d8',group:{grants:[54],language:1},desc:'<p>Проверка <strong>выступления</strong>. <span data-rich-node="dice" data-rich-payload="%7B%22formula%22%3A%22d20%2B5%22%7D">Бросить d20 + 5</span></p>'}
  const spark={...items[3],id:96,name:'Путеводный огонь',nameEn:'Guiding light',data:{
    lvl:1,level:1,concentration:true,classes:[51],damage:{range_attack:true,dices:[{count:1,dice_id:'d6'}]},
    desc:'Мягкий свет показывает путь в тумане.'}}
  items.push(spark)
  let concentration=null
  const values = {name:'Аделина',lvl:{level:4},race:{id:50,name:'Полуэльф'},classes:[{id:51,name:'Бард',level:4}],
    hp:{current:21,temp:2,max:{base:29,bonuses:[]}},notes:'Проверить карту библиотеки',resources:[],abilities_race:[{id:54}],
    spells:{slot_pools:{long_rest:[{level:1,total:4,used:1}]},tabs:[{key:'bard',name:'Бард',casting_ability:6,spells:[{id:53,key:'53'},{id:96,key:'spark'}]}]}}
  values.items={equipped:[],sections:[
    {id:'bag',name:'Рюкзак',slots:{chalk:0,rope:1},items:[
      {uid:'chalk',item_id:null,override:{name:'Мел'},count:3,params:{}},
      {uid:'rope',item_id:null,override:{name:'Верёвка'},count:1,params:{}}
    ]},
    {id:'case',name:'Футляр',slots:{},items:[]}
  ]}
  values.actions=[{uid:'journal',title:'Сделать запись',description:'Отметить находку в дневнике.',action_type:'free'}]
  for(const [i,name] of ['STR','DEX','CON','INT','WIS','CHA'].entries()) values[name]={value:{base:[9,16,14,12,10,18][i],bonuses:[]}}
  const hero = {id:27,uuid:'hero',templateId:1,templateName:'DND5',userId:7,version:4,data:{values},sourceId:1,sourceName:'DND5e',sourceVersionId:1,sourceVersion:'2014'}
  const portrait=structuredClone(hero)
  portrait.uuid='portrait'
  portrait.id=105
  delete portrait.data.values.notes
  Object.assign(portrait.data.values,{person_origin:'Моряк',person_alignment:'Хаотично-добрый',
    person_age:'29 лет',person_height:'170 см',person_eyes:'Серые',person_hair:'Тёмные',
    person_appearance:'Шрам на правой брови. Всегда носит старый компас.',
    person_traits:'Не оставляет друзей в беде.',person_ideals:'Свобода',
    person_backstory:'Выросла в портовом городе.',person_photos:[]})
  const vampire={id:28,uuid:'night',templateId:2,templateName:'VTM20',userId:7,version:1,sourceId:2,
    sourceName:'Vampire: TM',sourceVersionId:3,sourceVersion:'V20',
    data:{values:{char_name:'Агата',clan:'Тореадор',strength:2,mask:'Наблюдатель',blood_pool:{current:12,max:20},
      xp_total:{base:80,bonuses:[{value:4,name:'Сцена',readonly:true,source_label:'Пролог'}]},xp_spent:15,
      money:{order:[1],amounts:{1:216}},clan_weakness:'<p>Привязанность к <b>искусству</b></p>',
      disciplines:[{name:'Присутствие',value:3}],notes:'Записи хроники'}}}
  const runner={id:29,uuid:'runner',templateId:3,templateName:'CYBERPUNK_RED',userId:7,version:4,
    sourceId:3,sourceName:'Cyberpunk',sourceVersionId:4,sourceVersion:'RED',data:{system:'cyberpunk-red',schemaVersion:1,values:{
      identity:{handle:'Астра'},stats:{INT:6,REF:8,DEX:6,TECH:6,COOL:6,WILL:6,LUCK:6,MOVE:6,BODY:6,EMP:6},
      skills:[{key:'perception',rank:4,uid:'eye'}],roles:[{key:'solo',uid:'pilot',rank:4,choices:{}},{key:'netrunner',uid:'net',rank:4,choices:{}}],health:{current:40},luck:{current:6},
      humanity:{current:60},economy:{cashEb:500,ledger:[],housingKey:'cargo-container',lifestyleKey:'kibble'},
      progression:{ipAvailable:600,ipSpent:0,transactions:[],reputation:2},
      inventory:{spaces:[{uid:'pack',name:'Рюкзак'}],entries:[
        {uid:'deck',key:'cyberdeck-test',count:1},{uid:'soft',key:'program-armor',count:1}]},
      cyberware:{installations:[{uid:'foundation',key:'cyberware-neural-link'},{uid:'link',key:'cyberware-interface-plugs',parentUid:'foundation'}]},
      netrunning:{deckUid:'deck',loadedPrograms:[]},lifepath:{general:{culture:'Север'},notes:'Заметки'}
    }}}
  const glossary=[{id:24,typeId:1,value:'Общий',code:'common',desc:'Описание действия.'}]
  // Isolated D&D sheet for local resource, saving throw and wallet edits.
  const challenge=structuredClone(hero)
  challenge.uuid='challenge'
  challenge.data.values.hp={current:0,temp:0,max:{base:29,bonuses:[]}}
  challenge.data.values.states=[{uid:'tangle',effect_id:114,params:{}}]
  challenge.data.values.money={order:[3,2],amounts:{'3':12,'2':4}}
  challenge.data.values.items.sections[0].items[0].item_id=115
  challenge.data.values.items.sections[0].items[0].override=null
  items.push({id:114,typeId:18,name:'Опутан',data:{repeat_save:{ability:1,dc:12}}},
             {id:115,typeId:14,name:'Инструменты картографа',data:{desc:'Набор для работы с картами.'}})
  const lucky=structuredClone(hero)
  lucky.uuid='lucky'
  lucky.data.values.abilities_story=[{id:136,uid:'fortune'}]
  items.push({...items[4],id:136,typeId:18,name:'Второй шанс',data:{roll_triggers:[
    {key:'fortune',event:'any',action:'reroll',label:'Второй шанс',scopes:['attack']}
  ]}})
  const veiled=structuredClone(hero)
  veiled.uuid='veiled'
  const maze={...spark,id:192,name:'Малый лабиринт',nameEn:'Maze',
    data:{lvl:0,level:0,rolls:[{kind:'save',label:'Выход',save_ability:'int',save_dc:12,save_condition:'У двери'}]}}
  items.push(maze)
  veiled.data.values.spells.tabs[0].spells.push({id:192,key:'maze'})
  veiled.data.values.states=[{uid:'veil-1',effect_id:190,params:{}}]
  items.push({id:190,typeId:15,name:'Покров',compatibility:items[0].compatibility,data:{end_on:['attack'],on_end_effect:{id:191}}},
    {id:191,typeId:15,name:'След',compatibility:items[0].compatibility,data:{duration:{kind:'rounds',rounds:2}}})
  const relic=structuredClone(hero)
  relic.uuid='relic'
  relic.data.values.items.sections[0].items=[]
  relic.data.values.items.sections[0].slots={}
  items.push(
    {...items[3],typeId:12,id:230,name:'Броня странника',data:{armor:{ac:15,use_dex:false}}},
    {...items[3],typeId:19,id:231,name:'Аметистовый плащ',data:{armor_base:{allowed_base_item_ids:[230],magic_bonus:2},
      initial_charges:{mode:'fixed',value:4},attunement:'required',activation:'equipped'}},
    {...items[3],typeId:1,id:232,name:'Клинок',data:{attacks:[{dice_id:'d8',count:1}]}},
    {...items[3],typeId:19,id:233,name:'Светоч',data:{weapon:{base_item_id:232,magic_bonus:3},
      weapon_bonus_transfer:{title:'Защитное сияние'},attunement:'none',activation:'equipped'}})
  const concurrent=structuredClone(challenge)
  concurrent.uuid='concurrent'
  const apprentice=structuredClone(hero)
  apprentice.uuid='apprentice'
  apprentice.data.values.abilities_class=[{uid:'arcana',id:131}]
  const pack=apprentice.data.values.items.sections[0].items
  pack[0].params.creation={duration:{kind:'hours',value:8},on_expire:'vanish'}
  pack[1].params.creation={duration:{kind:'days',value:1},on_expire:'inert'}
  items.push(
    {...items[4],id:131,typeId:4,name:'Секреты школы',data:{level:1,ability_selection:{counts:[{level:1,count:1}]}}},
    {...items[4],id:132,typeId:4,name:'Утренний свет',data:{selection_parent_id:131,level:1,granted_spells:[{spell:96,ability:6}]}},
    {...items[4],id:133,typeId:4,name:'Высшее мастерство',data:{selection_parent_id:131,level:7}})
  let nextItemId=117
  items.push({...items[3],id:151,userId:7,name:'Архив смотрителя',nameEn:'Keeper archive',data:{lvl:1,level:1,
    time:{kind:'action'},range:{kind:'ranged',distance:30},duration:'Концентрация, 10 минут',
    concentration:true,components:{v:true,s:true},classes:[{id:51}],
    description:'<h2>Старый маяк</h2><p>На столе лежит журнал с записями дежурных.</p>'+
      '<table><thead><tr><th>Время</th><th>Наблюдение</th></tr></thead>'+
      '<tbody><tr><td rowspan="2">12:00</td><td>Ясно</td></tr><tr><td>Небольшая волна</td></tr>'+
      '<tr><td>18:00</td><td><strong>Туман</strong></td></tr>'+
      '<tr><td colspan="2">Следующая смена в полночь</td></tr></tbody></table>'+
      '<ol><li>Проверить огни<ul><li>Запас масла</li><li>Фитиль</li></ul></li><li>Вернуться к причалу</li></ol>'
  }})
  const skye=structuredClone(runner)
  skye.uuid='skye'
  skye.id=42
  skye.data.values.netrunning.nodes=[{uid:'entry',name:'Ворота',type:'password',dv:8},
    {uid:'archive',name:'Архив',type:'file',dv:6,parentUid:'entry'}]
  skye.data.values.netrunning.nodeUid='entry'
  const rested=structuredClone(hero)
  rested.uuid='rested'
  rested.id=45
  rested.data.values.name='Вега'
  rested.data.values.hp={current:4,temp:2,max:{base:29,bonuses:[]},hitDice:[{die:'d8',total:4,used:1}]}
  rested.data.values.resources=[{title:'Печати',value:1,total:4,short_rest:true,long_rest:false,color_point:'#38bdf8'}]
  rested.data.values.abilities_story=[{id:179,count:0,resource_version:1}]
  items.push({...items[4],id:179,typeId:18,name:'Свет в бутылке',data:{max_use:4,dawn_recovery:{mode:'roll',formula:'1d4'}}})
  const training={...structuredClone(hero),uuid:'training',id:116}
  const pupil=structuredClone(hero)
  pupil.uuid='pupil'
  pupil.id=38
  pupil.data.values.name='Тайна'
  pupil.data.values.abilities_race=[]
  items.push({...items[5],id:178,typeId:7,name:'Знак прилива',nameEn:'Tide mark',data:{
    desc:'После пробуждения дарует свет.',max_use:3,prereq:{min_stats:[{ability:1,value:10}]},
    asi:[{ability:2,bonus:1}],granted_spells:[{spell:96,ability:6}]
  }})
  const elixir=structuredClone(hero)
  elixir.uuid='elixir'
  elixir.id=37
  elixir.data.values.name='Веста'
  elixir.data.values.items.sections[0].items[0]={uid:'tonic',item_id:175,count:3,params:{}}
  const potion={...items[0],id:175,typeId:10,name:'Настой прилива',nameEn:'Tide tonic',data:{
    usable:{note:'Хранить в тени.',choices:[{key:'heal',name:'Исцеление',healing:'2d4+1'},
      {key:'shield',name:'Временные хиты',temporary_hp:'1d6'}]}}}
  items.push(potion)
  let application=null
  const doseRoll={formula:'2d4+1',dice:[2,3],total:6,applied:6}
  const courier=structuredClone(hero)
  courier.uuid='courier'
  courier.id=33
  courier.data.values.name='Аврора'
  courier.data.values.money={order:[3],amounts:{'3':10}}
  const mailRoom={session:{uuid:'mail',name:'Караван',status:'active',systemId:1,sourceVersionId:1,systemName:'DND5e',rulesVersion:'2014'},
    myRole:'player',myCharUuid:'courier',participants:[
      {charUuid:'courier',charId:33,data:courier.data,canOpenSheet:true},
      {charUuid:'peer',charId:34,data:{values:{name:'Мирра'}},canOpenSheet:false}
    ]}
  const letters=[{id:403,type:'chat_message',actorName:'Мирра',data:{senderCharUuid:'peer',recipientCharUuid:'courier',message:'Встретимся у ворот?'}}]
  let unread=true
  const offers=[{id:81,itemName:'Карта местности',senderName:'Мирра',recipientName:'Аврора',
     status:'pending',purpose:'transfer',senderCharUuid:'peer',recipientCharUuid:'courier'}]
  const heroes=new Map([[hero.uuid,hero],[vampire.uuid,vampire],[runner.uuid,runner]])
  const formulaEvents=new Map()
  const receipts=new Map()
  const chapter = {arcId:5,status:'ready',positionX:20,positionY:10,imageId:0,name:'Архив',number:'1',id:1,arcName:'Холодный берег'}
  const party = {session:{uuid:'table',name:'Маяк на скалах',status:'active',inviteCode:'TEST',displayCode:'DEMO',systemId:1,systemName:'DND5e',rulesVersion:'2014'},
    myRole:'gm',participants:[{charId:27,charUuid:'hero',role:'Игрок',canOpenSheet:true,data:hero.data}],currentChapter:chapter}
  const battle = {version:2,data:{active:false,round:0,turnIndex:0,combatants:[
    {uid:'npc-1',type:'npc',position:'reserve',initiative:11,override:{name:'Страж',hp:12},hpCurrent:12,hpTemp:2,side:'enemy',tieBreak:1}
  ]}}
  const graph={arcs:[{id:5,name:'Холодный берег'}],chapters:[chapter,{id:2,arcId:5,status:'draft',
    name:'Старый маяк',number:'2',positionX:290,positionY:10}],edges:[{id:2,arcId:5,fromChapterId:1,toChapterId:2}]}
  const scenes={scenes:[{id:11,chapterId:1,name:'Встреча в гавани',positionX:0,positionY:10,status:'ready'}],edges:[]}
  items.push(
    {...items[4],id:142,typeId:6,name:'Тролль',data:{hp:75}},
    {...items[4],id:143,typeId:2,name:'Старинный ключ',data:{desc:'От маяка'}})
  const blocks={items:[
    {id:71,sceneId:11,title:'Первый шаг',type:'text',width:300,data:{text:'Игроки выходят на причал.'},positionX:0,positionY:0},
    {id:72,sceneId:11,title:'У пристани',type:'list',width:300,data:{rows:[
      {left:'Мирра',right:'Там кто-то есть?',color:'#5cb0e8'},
      {left:'Страж',right:'Стойте! Проход закрыт.',color:'#f5b94a'}
    ]},positionX:340,positionY:0},
    {id:73,sceneId:11,title:'Встреча на мосту',type:'combat',width:300,data:{creatures:[
      {id:'simple-fisher',name:'Рыбак',kind:'simple',ac:12,hp:8,hpMax:13,count:2,description:'Старый знакомый'},
      {itemId:142,name:'Тролль',kind:'handbook',count:1}
    ]},positionX:0,positionY:260},
    {id:74,sceneId:11,title:'Находка',type:'reward',width:300,data:{items:[
      {itemId:143,name:'Старинный ключ',count:1}
    ]},positionX:340,positionY:260}
  ],edges:[{id:1,fromItemId:71,toItemId:72,sceneId:11},{id:2,fromItemId:73,toItemId:74,sceneId:11}]}
  const world={
    locations:[
      {id:41,name:'Порт',kind:'settlement',description:'Дома и причалы вокруг бухты. К маяку ведёт узкая тропа.',sortOrder:0,relations:[
        {type:'npc',id:53,note:'Знает тайный проход.'},{type:'quest',id:61,note:'Начало поисков'}],
        scenarioUsages:[{sceneId:11,blockCount:2}]},
      {id:42,name:'Таверна «Чёрный парус»',kind:'building',description:'Здесь собираются моряки.',parentLocationId:41,sortOrder:0,relations:[],scenarioUsages:[]},
      {id:43,name:'Зал с очагом',kind:'room',parentLocationId:42,sortOrder:0,relations:[],scenarioUsages:[]},
      {id:44,name:'Старый маяк',kind:'building',sortOrder:1,relations:[],scenarioUsages:[]}],
    npcs:[
      {id:53,name:'Мирра',role:'Смотрительница маяка',color:'#9b78e8',raceName:'Человек',raceItemId:31,
        description:'Встречает корабли у ворот. Вчера огонь на башне погас.',sortOrder:0,
        relations:[{type:'location',id:41,note:'Знает тайный проход.'},{type:'material',id:22,note:'Оставила у двери'}],
        scenarioUsages:[{sceneId:11,blockCount:1}]},
      {id:54,name:'Страж',role:'Начальник караула',color:'#4ea58b',sortOrder:1,bestiaryItemId:142,bestiaryItemName:'Тролль',
        relations:[],scenarioUsages:[]}],
    quests:[
      {id:61,name:'Огонь в бухте',status:'active',goal:'Вернуть свет на маяк до заката.',condition:'Найти ключ в таверне.',
        reward:'Десять золотых',consequences:'Корабль войдёт в порт.',notes:'Сложность проверки 12.',sortOrder:0,
        relations:[{type:'location',id:41,note:'Начало поисков'}],scenarioUsages:[]},
      {id:62,name:'Запасы',status:'planned',goal:'Пополнить запасы пресной воды.',sortOrder:1,relations:[],scenarioUsages:[]}],
    scenes:[{...scenes.scenes[0],chapterName:'Архив',chapterNumber:'1',arcName:'Холодный берег',locationId:41}]}
  const materials=[{id:22,name:'Записка',kind:'note',content:'Жду у маяка',noteStyle:'letter',
    relations:[{type:'npc',id:53,note:'Оставила у двери'}],scenarioUsages:[]}]
  let presentation={mode:'material',visible:true,materialId:22,broadcastMusic:false,showHealth:false,
    healthDisplay:'words',showGraveyard:false,displayScale:100,effect:'none',transition:'cut',revision:1}
  const arch='00000000-0000-0000-0000-000000000022'
  const box='00000000-0000-0000-0000-000000000023'
  const mesh=fs.readFileSync(new URL('../../frontend/tests/maps/fixtures/data/box-meshopt.glb',import.meta.url))
  const digest=createHash('sha256').update(mesh).digest('hex')
  const textures = ['box-pbr-basis-lz','box-pbr-uastc'].map((name,index)=>{
    const bytes=fs.readFileSync(new URL('../../frontend/tests/maps/fixtures/data/'+name+'.glb',import.meta.url))
    const id='00000000-0000-0000-0000-00000000002'+(index+4)
    const hash=createHash('sha256').update(bytes).digest('hex')
    return {bytes,id,hash,model:{uuid:id,id:'grid-'+index,tileType:'object',name,width:1,height:1,
      maxHeight:1,lodUrl:'/api/maps/models/'+id+'/lod?sha='+hash,assetBytes:{lod:bytes.length}}}
  })
  const map = {id:'library',name:'Затопленный зал',owned:true,subscribed:false,width:14,height:10,tileCount:70,objectCount:5,revision:1,publishedAt:null,tags:['Зал','Побережье'],rating:0,ratingCount:0,myRating:0,author:'Мастер',
    document:{version:2,kind:'tiles',width:14,height:10,tags:['Зал','Побережье'],tiles:Array.from({length:70},(_,i)=>({id:String(i),x:i%10+2,y:1+Math.floor(i/10),modelId:arch,level:0})),grid:{visible:true},objects:[
        {id:'table',kind:'table',x:3.5,y:6.5,scale:1.75,rotation:90},
        {id:'chest',kind:'chest',x:7.5,y:5.5,scale:1.5,open:false},
        {id:'study',kind:'crate',modelId:box,x:4.5,y:2.5,scale:1.35,rotation:0,placement:{tileId:'12',point:0}},
        {id:'stairs',kind:'stairs',x:6.5,y:3.5,scale:2},{id:'torch',kind:'torch',x:10.5,y:2.5,scale:1.5,open:true}],
      lights:[],areas:[],zones:[],sun:{enabled:true,angle:225,elevation:45}}}
  if(thumbnail)map.previewUrl='/api/maps/library/preview'
  const sessionMap = {...structuredClone(map),id:'copy',state:{fog:true,defaultVisibility:'hidden',
    zones:{},objects:{},tokens:[{id:'one',kind:'marker',name:'Аделина',x:3.5,y:2.5,size:1,color:'#b9a8ff',hidden:false}]}}
  const reports=[{id:101,userLogin:'Ирина',description:'Нет названия на карте',title:'Пропала подпись',
    pageUrl:'/maps',element:{client:'android',platform:'mobile',selector:'map'},status:'OPEN',approved:false,
    createdAt:'2026-12-10T09:00:00Z',waitingForAnswer:true,messages:[{id:1,sender:'AI',message:'На какой карте?'}],
    timing:{totalMs:90000,beforeWorkMs:32000,phases:[{phase:'analysis',durationMs:60000},{phase:'test',durationMs:30000}]}}]
  const adminUsers=[{id:8,login:'Друид',roles:[],createdAt:'2026-12-10T09:00:00Z'}]
  const runs=[{id:10,code:'recount',name:'Пересчитать',status:'RUNNING',current:32,total:50,startedAt:'2026-12-10T09:00:00Z'}]
  const occurrences=[{id:12,number:1,name:'Отплытие',date:'2026-01-21',changedAt:'2026-01-01T10:00:00Z',sectionId:15,entryCount:1}]
  const journal={uuid:'journal-a',kind:'session',sessionUuid:'table',name:'Дневник',playersCanEdit:false,graph:{revision:7},
    sections:[{id:15,occurrenceId:12,title:'Отплытие',date:'2026-01-21',events:[{
      id:91,type:'event',title:'Порт',desc:'Команда получает послание.',payload:{},changedAt:'2026-01-04T10:00:00Z'
    }]}]}
  const worlds=[]
  const tunes = [
    {id:11,name:'Дорога к маяку',isSystem:true,albumIds:[3],durationSec:45,tags:[]},
    {id:12,name:'Шум прибоя',isSystem:false,albumIds:[4],durationSec:45,tags:[{id:7,name:'Берег'}]},
  ]
  const albums = [{id:3,name:'Странствия',isSystem:true,author:'Тестовый набор',trackCount:1},
    {id:4,name:'Гавань',color:'#2d927c',trackCount:1}]
  const tags = [{id:7,name:'Берег'}]
  let sound = {}
  let albumOrder=[]
  const playUrl = id=>'https://audio.fixture.test/'+id+'.wav'
  let tutorials = [
    {flowId:'character',sourceKey:'edition:2',device:'mobile',revision:58,status:'completed'},
    {flowId:'session-dm',sourceKey:'source:1',device:'desktop',revision:58,status:'dismissed'},
    {flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'},
    ...[1,3,4].flatMap(id=>['mobile','desktop'].map(device=>({flowId:'character',sourceKey:'edition:'+id,device,
      revision:55,status:'completed'})))
  ]
  const uploads = new Map()
  if(thumbnail){
    uploads.set(9001,thumbnail)
    portrait.data.values.person_photos.push({uid:'harbour',imageId:9001,url:'/api/storage/images/9001',name:'Порт.png'})
  }
  let flatMap
  let mapDisplay={visible:false,revision:1}
  const show={...presentation,sessionName:party.session.name,mode:'combat',showHealth:true,showGraveyard:true}
  const tabletop={active:true,round:3,currentUid:'second',sessionName:party.session.name,combatants:[
    {uid:'first',type:'player',name:'Аделина',color:'#b9a8ff',states:[],health:{kind:'ok',label:'В порядке'}},
    {uid:'second',type:'npc',name:'Хранитель маяка',color:'#e9954a',states:[{name:'Ускорение',color:'#9ddc9e'}],
      health:{kind:'hurt',label:'Ранен',current:12,maximum:30}},
    {uid:'third',type:'player',name:'Астра',color:'#64c4ed',states:[],health:{kind:'ok',label:'В порядке'}}
  ],graveyard:[{key:'one',name:'Тень',count:2}]}
  return {
    context,user,sources,types,items,spark,concentration,values,hero,portrait,runner,glossary,challenge,
    lucky,veiled,relic,concurrent,apprentice,nextItemId,skye,rested,pupil,training,elixir,potion,application,
    doseRoll,courier,mailRoom,letters,unread,offers,heroes,formulaEvents,receipts,chapter,party,
    battle,graph,scenes,blocks,world,materials,presentation,arch,box,mesh,digest,textures,map,
    sessionMap,reports,adminUsers,runs,occurrences,journal,worlds,tunes,albums,tags,sound,albumOrder,
    playUrl,tutorials,uploads,flatMap,mapDisplay,show,tabletop,
  }
}
