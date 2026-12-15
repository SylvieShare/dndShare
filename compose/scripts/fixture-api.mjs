import fs from 'node:fs'
import {createHash} from 'node:crypto'
import {applyDocumentPatches} from '../../frontend/src/shared/lib/documentPatch.js'

// Synthetic contract data for the local Compose smoke tests. Never connects to a real account.
export function fixtureApi(signedIn = false, {thumbnail} = {}) {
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
  const vampire={id:28,uuid:'night',templateId:2,templateName:'VTM20',userId:7,version:1,sourceId:2,
    sourceName:'Vampire: TM',sourceVersionId:3,sourceVersion:'V20',
    data:{values:{char_name:'Агата',clan:'Тореадор',strength:2,mask:'Наблюдатель',blood_pool:{current:12,max:20},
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
  items.push({id:190,typeId:15,name:'Покров',data:{end_on:['attack'],on_end_effect:{id:191}}},
    {id:191,typeId:15,name:'След',data:{duration:{kind:'rounds',rounds:2}}})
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
  const decalImages=[]
  const sealId='11111111-2222-4333-8444-555555555555'
  let decalPng
  let flatMap
  let mapDisplay={visible:false,revision:1}
  const show={...presentation,sessionName:party.session.name,mode:'combat',showHealth:true,showGraveyard:true}
  const tabletop={active:true,round:3,currentUid:'second',sessionName:party.session.name,combatants:[
    {uid:'first',type:'player',name:'Аделина',color:'#b9a8ff',states:[],health:{kind:'ok',label:'В порядке'}},
    {uid:'second',type:'npc',name:'Хранитель маяка',color:'#e9954a',states:[{name:'Ускорение',color:'#9ddc9e'}],
      health:{kind:'hurt',label:'Ранен',current:12,maximum:30}},
    {uid:'third',type:'player',name:'Астра',color:'#64c4ed',states:[],health:{kind:'ok',label:'В порядке'}}
  ],graveyard:[{key:'one',name:'Тень',count:2}]}
  const feeds=new Map()
  function refresh(path) {
    for(const res of feeds.get(path)||[])res.write('data: refresh\n\n')
  }
  const requests = []
  async function handle(req,res) {
    const url=new URL(req.url,'http://127.0.0.1')
    const p=url.pathname.slice(4)
    requests.push(req.method+' '+p)
    if(['/sessions/table/map-events','/sessions/table/global-map-events','/public/sessions/DEMO/map-events',
        '/public/sessions/FLAT/map-events','/public/sessions/DEMO/presentation/events','/public/sessions/SHOW/presentation/events'].includes(p)){
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      if(!feeds.has(p))feeds.set(p,new Set())
      feeds.get(p).add(res)
      res.write(p.endsWith('map-events')?'retry: 3000\ndata: refresh\n\n':'retry: 3000\n\n')
      res.on('close',()=>feeds.get(p)?.delete(res))
      return
    }
    if(signedIn && p==='/storage/videos' && req.method==='POST') {
      const blocks=[]
      for await(const b of req)blocks.push(b)
      const binary=Buffer.concat(blocks)
      if(!binary.includes('video/webm') || !binary.includes(Buffer.from([26,69,223,163])))return reply({},400)
      return reply({upload_id:1071,url:'https://storage.yandexcloud.net/dndshare/fixtures/clip.webm'})
    }
    if(signedIn && p==='/music/tracks' && req.method==='POST') {
      const blocks=[]
      for await(const b of req)blocks.push(b)
      const binary=Buffer.concat(blocks)
      if(!binary.includes('audio/wav')||!binary.includes('RIFF'))return reply({},400)
      tunes.push({id:13,name:'Проба звука',isSystem:false,albumIds:[],tags:[],durationSec:45})
      return reply(tunes.at(-1))
    }
    if(p==='/maps/decals' && signedIn){
      if(req.method==='GET')return reply(decalImages)
      if(req.method==='POST'){
        const chunks=[]
        for await(const part of req)chunks.push(part)
        const bytes=Buffer.concat(chunks)
        const form=bytes.toString('latin1')
        const name=form.match(/name="name"\r\n\r\n([^\r\n]+)/)?.[1]
        const start=bytes.indexOf(Buffer.from([137,80,78,71,13,10,26,10]))
        const end=bytes.indexOf('IEND',start)
        if(start<0 || end<start || !name || !form.includes('name="category"\r\n\r\ncustom'))return reply({},400)
        decalPng=bytes.subarray(start,end+8)
        const image={name:Buffer.from(name,'latin1').toString('utf8'),category:'custom',id:sealId,
          imageUrl:'/api/map-decal-images/'+sealId,pixelWidth:decalPng.readUInt32BE(16),pixelHeight:decalPng.readUInt32BE(20)}
        decalImages.push(image)
        return reply(image,201)
      }
    }
    if(p==='/map-decal-images/'+sealId && decalPng){
      res.writeHead(200,{'Content-Type':'image/png'})
      return res.end(decalPng)
    }
    const itemSlot = p.startsWith('/items/117/') ? p.split('/').pop().split('-')[0] : ''
    const heroIcon = p==='/char/hero/icon-image'
    const art = heroIcon ? hero : ['cover','icon'].includes(itemSlot) && items.find(r=>r.id===117)
    const field = (itemSlot || 'icon') + 'ImageUrl'
    if(signedIn && art && req.method==='DELETE' && (heroIcon || p==='/items/117/'+itemSlot)) {
      art[field]=null
      if(heroIcon)hero.version++
      return reply({},heroIcon?200:204)
    }
    if(signedIn && (p==='/storage/images' || art && p.endsWith('-image')) && req.method==='POST') {
      const blocks=[]
      for await(const b of req)blocks.push(b)
      const binary=Buffer.concat(blocks)
      const offset=binary.indexOf(Buffer.from([137,80,78,71,13,10,26,10]))
      const end=binary.indexOf(Buffer.from([73,69,78,68,174,66,96,130]),offset)
      if(offset<0 || end<offset+24)return reply({},400)
      const image=binary.subarray(offset,end+8)
      const icon=binary.subarray(0,offset).includes('character_icon')
      const width=image.readUInt32BE(16),height=image.readUInt32BE(20)
      if((icon||heroIcon) && (width!==height||width>256))return reply({},400)
      const id=101+uploads.size
      uploads.set(id,image)
      if(art){
        art[field]='/api/storage/images/'+id
        if(heroIcon)hero.version++
        return reply({[field]:art[field],[(itemSlot || 'icon')+'ImageId']:id})
      }
      return reply({upload_id:id,url:'/api/storage/images/'+id,width,height})
    }
    if(signedIn && p.startsWith('/storage/images/') && req.method==='GET'){
      const image=uploads.get(Number(p.split('/').pop()))
      if(!image)return reply({},404)
      res.writeHead(200,{'Content-Type':'image/png','Cache-Control':'no-store'})
      return res.end(image)
    }
    let raw=''
    for await(const b of req)raw+=b
    const body=raw?JSON.parse(raw):{}
    function reply(data, code=200){
      res.writeHead(code,{'Content-Type':'application/json','Cache-Control':'no-store'})
      res.end(JSON.stringify(data))
    }
    if(p==='/user/checkAuth') return reply(signedIn?{auth:true,user}:{auth:false})
    if(p==='/user/auth'||p==='/user/registration'){
      signedIn=body.login==='demo' && body.password==='demo'
      return reply(signedIn?{auth:true,user}:{auth:false})
    }
    if(p==='/user/logout'){signedIn=false;return reply({},204)}
    if(p==='/sources') return reply({sources})
    if(p==='/build-info')return reply({version:'test'})
    if(p==='/text')return reply({texts:[]})
    if(p==='/inventory/icon-presets')return reply({presets:[]})
    if(p==='/cyberpunk-red/catalogue')return reply({items:[
      {id:90,typeId:20,name:'Линия',data:{red_key:'cyberware-neural-link',red_kind:'cyberware',facts:{price:500,slots:5,foundation:true,cyberCategory:'neuralWare',humanity:7,humanityRoll:'2d6'}}},
      {id:91,typeId:20,name:'Интерфейсные разъёмы',data:{red_key:'cyberware-interface-plugs',red_kind:'cyberware',facts:{price:500,size:1,cyberCategory:'neuralWare',humanity:7,humanityRoll:'2d6'}}},
      {id:92,typeId:20,name:'Световая татуировка',data:{red_key:'cyberware-light-tattoo',red_kind:'cyberware',facts:{price:100,size:1,cyberCategory:'fashionware',humanity:0,humanityRoll:'0'}}},
      {id:88,typeId:20,name:'Кибердека',data:{red_key:'cyberdeck-test',red_kind:'cyberdeck',facts:{price:150,slots:5}}},
      {id:89,typeId:20,name:'Защита',data:{red_key:'program-armor',red_kind:'program',facts:{price:50,size:1,rez:7,programClass:'defender'}}},
      {id:87,typeId:20,name:'Куртка',data:{red_key:'clothing-jacket',red_kind:'clothing',facts:{price:50}}},
    ]})
    if(p==='/templates') return reply({templates:[{id:1,name:'DND5'},{id:2,name:'VTM20'},{id:3,name:'CYBERPUNK_RED'}]})
    if(p==='/item-types') return reply({types})
    if(p==='/content-sources') return reply({sources:items[0].contentSources})
    if(p==='/suggest/search'){
      const q=url.searchParams.get('q').toLowerCase()
      return reply({items:glossary.filter(r=>(r.value+' '+r.code).toLowerCase().includes(q)),types:[{id:1,name:'Языки'}]})
    }
    if(p==='/suggest/types')return reply({items:[{id:1,name:'Языки'}]})
    if(p==='/suggest/batch')return reply({items:{1:[{id:1,typeId:1,value:'Общий'}],
      3:[{id:3,typeId:3,value:'Лёгкие доспехи'}],12:[{id:5,typeId:12,value:'Холод'}]}})
    if(p==='/suggest/24')return reply({items:[{id:24,typeId:24,value:'Помощь',code:'help',desc:'Описание действия.'}]})
    if(p==='/suggest/1'&&req.method==='POST'&&signedIn){
      const row={...body,id:88,typeId:1,userId:7}
      glossary.push(row)
      return reply(row)
    }
    if(p==='/suggest/1')return reply({items:glossary})
    if(p==='/items'&&signedIn&&req.method==='POST'){
      while(items.some(row=>row.id===nextItemId)) nextItemId++
      const id=nextItemId++
      const row={id,name:body.name,userId:user.id,typeId:body.typeId,data:body.data,changedAt:'2026-12-01',
        compatibility:body.compatibility,contentSources:[]}
      items.push(row)
      return reply(row)
    }
    if(p==='/items/151'&&signedIn&&req.method==='PUT'){
      const target=items.find(r=>r.id===151)
      if(!target||target.userId!==user.id)return reply({},403)
      Object.assign(target,body)
      return reply({},204)
    }
    if(p==='/items/117'&&signedIn&&req.method==='PUT'){
      const target=items.find(r=>r.id===117)
      if(!target)return reply({},404)
      Object.assign(target,body)
      return reply({},204)
    }
    if(p==='/items/117'&&signedIn&&req.method==='DELETE'){
      const index=items.findIndex(r=>r.id===117)
      if(index===-1)return reply({},404)
      items.splice(index,1)
      return reply({},204)
    }
    if(p.startsWith('/items')){
      const q=url.searchParams.get('q')?.toLowerCase()||''
      const type=Number(url.searchParams.get('typeId'))
      const ids=url.searchParams.get('ids')?.split(',').map(Number)
      return reply({items:items.filter(i=>(!ids||ids.includes(i.id))&&(!type||i.typeId===type)&&(i.name+' '+i.nameEn).toLowerCase().includes(q))})
    }
    if(p==='/error-reports'&&req.method==='POST'){
      if(!body.element?.selector||!body.description||!body.pageUrl)return reply({},400)
      const row={...body,id:102,status:'OPEN',approved:false}
      reports.unshift(row)
      return reply({id:102},201)
    }
    if(!signedIn)return reply({},401)
    if(p==='/admin-panel/users')return reply({users:adminUsers})
    if(p==='/admin-panel/users/8/roles'&&req.method==='POST'){
      adminUsers[0].roles.push(body.role)
      return reply({},200)
    }
    if(p==='/admin-panel/logs')return reply({logs:[{id:1,type:'Error',path:'/maps',desc:'Тестовая ошибка'}]})
    if(p==='/admin-panel/jobs')return reply({runs})
    if(p==='/admin-panel/jobs/available')return reply({jobs:[{code:'recount',name:'Пересчитать',description:'Обновить счётчики'}]})
    if(p==='/admin-panel/error-reports'||p==='/error-report-review/reports')return reply({reports})
    if(p==='/admin-panel/error-reports/101/messages'&&req.method==='POST'){
      const row=reports.find(r=>r.id===101)
      row.waitingForAnswer=false
      row.messages.push({id:2,sender:'ADMIN',message:body.message})
      return reply(row.messages.at(-1),201)
    }
    if(p==='/account/tutorials' && req.method==='GET')return reply({tutorials})
    if(p==='/account/tutorials' && req.method==='PUT'){
      tutorials=tutorials.filter(t=>!(t.flowId===body.flowId&&t.device===body.device&&t.sourceKey===body.sourceKey))
      tutorials.push(body)
      return reply(body)
    }
    if(p==='/account/tutorials/reset' && req.method==='POST'){
      tutorials=tutorials.filter(t=>!(t.flowId===body.flowId&&t.device===body.device&&t.sourceKey===body.sourceKey))
      return reply({},204)
    }
    if(p==='/account/storage')return reply({fileCount:3,usedBytes:44000,unknownFileCount:1,
      breakdown:[{kind:'image',label:'Изображения',count:2,bytes:12000},{kind:'music',label:'Музыка',count:1,bytes:32000}],
      files:[{id:1,source:'images',kind:'image',name:'Башня на холме',fileSize:12000},
             {id:2,source:'images',kind:'image',name:'Мастерская'},
             {id:1,source:'tracks',kind:'music',name:'Ночной берег',fileSize:32000}]})
    if(p==='/account/game-context'){
      const source=sources.find(s=>s.versions.some(v=>v.id===body.sourceVersionId))
      user.gameContext={sourceId:source.id,sourceName:source.name,sourceVersionId:body.sourceVersionId,version:source.versions.find(v=>v.id===body.sourceVersionId).version}
      return reply({gameContext:user.gameContext})
    }
    if(p==='/chars'&&req.method==='POST'){
      const source=sources.find(s=>s.versions.some(v=>v.id===body.sourceVersionId))
      const templateName=['','DND5','VTM20','CYBERPUNK_RED'][body.templateId]
      if(!source || !templateName || !body.data?.values)return reply({},400)
      const charId=27+heroes.size, uuid='test-'+charId
      heroes.set(uuid,{...body,uuid,id:charId,userId:user.id,version:1,templateName,sourceId:source.id,
        sourceName:source.name,sourceVersion:source.versions.find(v=>v.id===body.sourceVersionId).version})
      return reply({uuid,charId})
    }
    if(p==='/chars')return reply({chars:[...heroes.values()],sessionsByChar:{hero:[{name:party.session.name,uuid:'table'}]}})
    const key=p.split('/')[2]
    const entry=key==='relic'?relic:key==='veiled'?veiled:key==='rested'?rested:key==='skye'?skye:key==='pupil'?pupil:key==='elixir'?elixir:key==='challenge'?challenge:key==='concurrent'?concurrent:key==='apprentice'?apprentice:key==='lucky'?lucky:key==='courier'?courier:heroes.get(key)
    if(entry && p==='/char/'+key && req.method==='DELETE' && key.startsWith('copy-')){
      heroes.delete(key)
      return reply({},204)
    }
    if(entry && p==='/char/'+key && req.method==='GET')return reply(entry)
    if(p==='/char/elixir/sessions')return reply({sessions:[party.session]})
    if(p==='/char/elixir/item-transfers' && req.method==='GET')
      return reply({transfers:application?.status==='pending'?[application]:[]})
    if(req.method==='POST' && ['/char/elixir/usable-use','/char/elixir/item-transfers'].includes(p)){
      const id=body.clientActionId
      if(!id)return reply({},400)
      if(receipts.has(id))return reply(receipts.get(id))
      if(body.version!==entry.version||body.entryUid!=='tonic'||body.source!=='items')return reply({},409)
      const bottle=entry.data.values.items.sections[0].items.find(r=>r.uid==='tonic')
      if(!bottle||bottle.count<1)return reply({},409)
      const own=p.endsWith('/usable-use')
      if(own&&body.optionKey!=='heal')return reply({},400)
      if(!own && (body.purpose!=='use'||body.sessionUuid!=='table'||body.recipientCharUuid!=='dm'||body.optionKey!=='shield'))
        return reply({},400)
      bottle.count--
      if(!bottle.count)entry.data.values.items.sections[0].items=entry.data.values.items.sections[0].items.slice(1)
      entry.version++
      if(own)entry.data.values.hp.current+=doseRoll.applied
      else application={id:501,eventId:610,itemName:potion.name,source:'items',status:'pending',
        senderName:'Веста',senderCharUuid:'elixir',addressedToDm:true,recipientCharUuid:'',recipientName:'Мастер',
        purpose:'use',application:{name:potion.name,option:'shield',temporaryHp:'1d6',effects:[],note:'До отдыха'}}
      const receipt=own?{result:{healing:doseRoll,effects:[],note:'Хранить в тени.'}}:{transfer:structuredClone(application)}
      receipts.set(id,receipt)
      return reply(receipt)
    }
    if(p==='/sessions/table/application-targets')return reply({targets:[
      {kind:'character',charUuid:'hero',name:'Аделина',hp:{current:21,max:29,temp:2}},
      {kind:'npc',npcUid:'npc-1',encounterId:72,name:'Страж',letter:'А',hp:{current:12,max:12,temp:2}}]})
    if(p==='/sessions/table/events/610/application' && req.method==='POST'){
      if(!application||body.decision!=='accept'||body.target.kind!=='npc'||body.target.npcUid!=='npc-1'||body.target.encounterId!==72)
        return reply({},409)
      if(application.status==='pending'){
        application.status='accepted'
        application.resolvedTarget={...body.target,name:'Страж'}
        application.applicationResult={temporaryHp:{formula:'1d6',dice:[5],total:5,applied:3},effects:[],note:'До отдыха'}
        const npc=battle.data.combatants.find(row=>row.uid==='npc-1')
        if(npc)npc.hpTemp=5
      }
      return reply({transfer:application})
    }
    if(p==='/sessions/mail')return reply(mailRoom)
    if(p==='/sessions/mail/occurrences'&&req.method==='GET')return reply({occurrences:[]})
    if(p==='/sessions/mail/live'){
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      const first={roster:{sequence:1,fromSequence:0,data:mailRoom.participants,patches:[]},chronicle:{events:[],updates:[]}}
      res.write('event: update\ndata: '+JSON.stringify(first)+'\n\n')
      const timer=setInterval(()=>res.write(': heartbeat\n\n'),10000)
      res.on('close',()=>clearInterval(timer))
      return
    }
    if(p==='/char/courier/sessions')return reply({sessions:[mailRoom.session]})
    if(p==='/char/courier/item-transfers' && req.method==='GET')return reply({transfers:offers})
    if(p==='/char/courier/item-transfers/81/resolve' && req.method==='POST') {
      if(!offers.length||!['accept','reject'].includes(body.decision))return reply({},409)
      const transfer=offers.shift()
      if(body.decision==='accept'){
        courier.data.values.items.sections[0].items.push({uid:'map',item_id:null,override:{name:transfer.itemName},count:1,params:{}})
        courier.version++
      }
      return reply({transfer:{...transfer,status:body.decision==='accept'?'accepted':'rejected'}})
    }
    if(p==='/char/courier/interactions' && req.method==='GET') {
      if(url.searchParams.get('sessionUuid')!=='mail')return reply({},403)
      return reply({events:url.searchParams.has('peer')?letters:unread?letters.filter(row=>row.id===403):[],hasMore:false})
    }
    if(p==='/char/courier/interactions/read' && req.method==='POST'){
      if(body.sessionUuid!=='mail'||body.peerUuid!=='peer'||body.throughId!==403)return reply({},409)
      unread=false
      return reply({},204)
    }
    if(p==='/char/courier/interactions' && req.method==='POST'){
      if(body.recipientCharUuid!=='peer'||body.sessionUuid!=='mail'||!body.clientActionId)return reply({},409)
      if(!letters.some(row=>row.clientActionId===body.clientActionId))letters.unshift({id:410,type:body.type,
        clientActionId:body.clientActionId,actorName:'Аврора',data:{senderCharUuid:'courier',
        recipientCharUuid:'peer',message:body.message,status:'pending'}})
      return reply({event:letters[0]})
    }
    if(entry && p==='/char/'+key+'/item-transfers')return reply({transfers:[]})
    if(entry && p==='/char/'+key+'/interactions')return reply({events:[],hasMore:false})
    if(entry && p==='/char/'+key+'/journals'&&req.method==='POST')return reply({journal:{uuid:'diary',sections:[]},sources:[]})
    if(entry && p==='/char/'+key+'/journal')return reply({sources:[],journal:null,canSelectSource:true,canEdit:false})
    if(key==='veiled' && p==='/char/veiled/concentration' && req.method==='GET')
      return reply({concentration:{id:'b941ba17-b445-4fee-ad36-c815ea7832db',name:spark.name,spellId:96,effects:[]}})
    if(entry && p==='/char/'+key+'/concentration' && req.method==='GET')return reply({concentration})
    if(entry && req.method==='POST' && (p==='/char/'+key+'/spell-cast'||p==='/char/'+key+'/concentration')){
      if(receipts.has(body.clientActionId))return reply(receipts.get(body.clientActionId))
      if(!body.clientActionId||body.version!==entry.version)return reply({},409)
      let result={transfers:[]}
      if(p.endsWith('spell-cast')){
        if(body.spellId!==96||body.castLevel!==1||body.entryKey!=='spark')return reply({},400)
        if(body.spendSlot)entry.data.values.spells.slot_pools[body.pool][0].used++
      }
      concentration=body.endId?null:{id:'90cb50e9-38d4-40ab-812a-1e4ffb2b364d',name:spark.name,spellId:96,effects:[]}
      if(p.endsWith('/concentration'))result={concentration}
      entry.version++
      receipts.set(body.clientActionId,result)
      return reply(result)
    }
    if(entry && p==='/char/'+key+'/sessions')return reply({sessions:['hero','challenge','lucky','veiled'].includes(key)?[party.session]:[]})
    if(entry && p==='/char/'+key+'/clone' && req.method==='POST') {
      const uuid='copy-'+key
      heroes.set(uuid,{...structuredClone(entry),id:999,uuid})
      return reply({uuid})
    }
    if(entry && p==='/char/'+key+'/edition' && req.method==='PUT'){
      if(!body.confirmed||body.version!==entry.version||!key.startsWith('copy-'))return reply({},409)
      const version=sources.find(s=>s.id===entry.sourceId)?.versions.find(v=>v.id===body.sourceVersionId)
      if(!version)return reply({},400)
      entry.sourceVersionId=version.id
      entry.sourceVersion=version.version
      entry.version++
      return reply(entry)
    }
    if(entry && ['hero','challenge','lucky','veiled'].includes(key) && req.method==='POST' && p==='/char/'+key+'/dice-roll'){
      const id=body.clientActionId
      if(receipts.has(id))return reply(receipts.get(id))
      if(!id||body.version!==entry.version||body.sessionUuid!=='table'||!body.prepared?.request)return reply({},409)
      const plan=body.prepared
      if(body.patches?.length){
        if(body.before?.length!==body.patches.length)return reply({},400)
        entry.data=applyDocumentPatches(structuredClone(entry.data),body.patches)
        entry.version++
      }
      const dice=plan.mode==='normal'?[14]:[3,14]
      const selected=plan.mode==='disadvantage'?3:14
      const bonus=plan.flat+plan.bonusTotal
      if(body.statusSave){
        const {before,success,failure,dc}=body.statusSave
        if(JSON.stringify(entry.data.values.states)!==JSON.stringify(before))return reply({},409)
        entry.data.values.states=selected+bonus>=dc?success:failure
        entry.version++
      }
      const result={version:entry.version,eventId:308,roll:{title:plan.request.title,mode:plan.mode,rolls:dice,selected,
        bonus,total:selected+bonus,expression:'d20',karmicDice:{before:0,after:-0.4}}}
      receipts.set(id,result)
      return reply(result)
    }
    if(key==='skye' && req.method==='POST' && p==='/char/skye/red-roll'){
      if(receipts.has(body.actionId))return reply(receipts.get(body.actionId))
      if(body.version!==entry.version || !body.actionId)return reply({},409)
      const net=entry.data.values.netrunning
      if(body.kind!=='interface'||!net.connected)return reply({},400)
      if(body.mode==='backdoor' && body.targetNodeUid==='entry' && net.actionsRemaining>0){
        net.nodes[0].unlocked=true
        net.actionsRemaining--
      }else if(body.mode==='virus' && net.nodeUid==='archive' && net.virus?.spent===net.virus?.required){
        net.virus.spent=0
      }else return reply({},400)
      const result={version:++entry.version,roll:{total:13,base:4,dice:[9],success:true,title:body.title,dv:body.dv}}
      receipts.set(body.actionId,result)
      return reply(result)
    }
    if(entry && key==='runner' && req.method==='POST' && p==='/char/runner/red-roll'){
      if(receipts.has(body.actionId))return reply(receipts.get(body.actionId))
      if(body.version!==entry.version || !body.actionId)return reply({},409)
      entry.data.values.luck.current-=body.luck||0
      const result={version:++entry.version,roll:{total:16,dice:[6],base:10,title:body.title,luckSpent:body.luck||0}}
      receipts.set(body.actionId,result)
      return reply(result)
    }
    if(entry && p==='/char/'+key+'/data'){
      const fingerprint=key+':'+body.mutationId
      if(receipts.has(fingerprint)){
        const prior=receipts.get(fingerprint)
        return prior.raw===raw?reply(prior.receipt):reply({},400)
      }
      if(!body.mutationId||!Array.isArray(body.patches))return reply({},400)
      if(body.baseVersion!==entry.version)return reply({},409)
      try { entry.data=applyDocumentPatches(structuredClone(entry.data),body.patches) }
      catch { return reply({},400) }
      const receipt={fromVersion:entry.version,version:++entry.version,mutationId:body.mutationId,patches:body.patches}
      receipts.set(fingerprint,{receipt,raw})
      return reply(receipt)
    }
    if(p==='/handbook/sync')return reply({protocol:1,full:true,hasMore:false,serverTime:'2026-01-01',cursor:'head',
      entries:items.map(item=>({item,id:item.id,changedAt:item.changedAt,revision:1,deleted:false})),metadata:{types},visibleIds:items.map(i=>i.id)})
    if(p==='/sessions')return reply({sessions:[party]})
    if(p==='/sessions/table')return reply(party)
    if(p==='/sessions/table/live') {
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      const first={roster:{sequence:1,fromSequence:0,data:party.participants,patches:[]},connectedScreens:2,
        chronicle:{baseline:application?[{id:610,type:'item_transfer',actorName:'Веста',
          sessionOwnerUserId:7,action:'Применение · Настой прилива',data:application}]:[],events:[],updates:[]}}
      res.write('event: update\ndata: '+JSON.stringify(first)+'\n\n')
      const timer=setInterval(()=>res.write(': heartbeat\n\n'),10000)
      res.on('close',()=>clearInterval(timer))
      return
    }
    if(p==='/sessions/table/encounter') {
      if(req.method==='GET')return reply(battle)
      if(req.method!=='PATCH' || !body.mutationId || !Array.isArray(body.patches))return reply({},400)
      if(receipts.has(body.mutationId))return reply(receipts.get(body.mutationId))
      if(body.baseVersion!==battle.version)return reply({},409)
      try { battle.data=applyDocumentPatches(structuredClone(battle.data),body.patches) }
      catch { return reply({},400) }
      const result={fromVersion:battle.version,version:++battle.version,mutationId:body.mutationId,patches:body.patches}
      receipts.set(body.mutationId,result)
      return reply(result)
    }
    if(p==='/public/sessions/DEMO/encounter')return reply({active:battle.data.active,round:battle.data.round,
      combatants:battle.data.combatants.filter(c=>c.position==='combat').map(c=>({uid:c.uid,name:c.override?.name||'Аделина'}))})
    if(p==='/sessions/table/settings' && req.method==='PATCH'){
      const [group,field]=body.key.split('.')
      party.session.settings??={}
      party.session.settings[group]??={}
      party.session.settings[group][field]=body.value
      return reply({},204)
    }
    if(p==='/sessions/table/chapter-graph')return reply(graph)
    if(p==='/sessions/table/chapters/1/scene-graph')return reply(scenes)
    if(p==='/sessions/table/scenes/11/block-graph')return reply(blocks)
    if(p==='/sessions/table/scenes/11/items' && req.method==='POST'){
      const created={id:100+blocks.items.length,sceneId:11,positionX:body.x,positionY:body.y,
        title:body.title,type:body.type,data:body.data,materialId:body.materialId,width:body.width}
      blocks.items.push(created)
      return reply(created,201)
    }
    if(p.startsWith('/sessions/table/scenes/11/items/') && req.method==='PATCH'){
      const record=blocks.items.find(r=>r.id===Number(p.split('/').pop()))
      if(!record || body.type)return reply({},400)
      if(body.dataChanged)record.data=body.data
      if(body.materialChanged)record.materialId=body.materialId
      if(body.title!=null)record.title=body.title
      if(body.width!=null)record.width=Math.min(640,Math.max(220,body.width))
      return reply(record)
    }
    if(p==='/sessions/table/world')return reply(world)
    if(p==='/session-images')return reply({images:[]})
    if(p==='/sessions/table/materials'&&req.method==='GET')return reply({materials})
    const entity=p.match(/^\/sessions\/table\/(locations|npcs|quests|materials)(?:\/(\d+))?(\/move)?$/)
    if(entity && req.method!=='GET') {
      const [,section,id,move]=entity
      const catalog={...world,materials}, list=catalog[section],type=section.slice(0,-1)
      let row=list.find(r=>r.id===Number(id))
      if(!row && req.method!=='POST')return reply({},404)
      if(move){
        if(section!=='locations'||req.method!=='PATCH')return reply({},400)
        const rest=list.filter(item=>item!==row&&(item.parentLocationId??null)===body.parentLocationId)
        const before=rest.findIndex(item=>item.id===body.beforeLocationId)
        row.parentLocationId=body.parentLocationId
        rest.splice(before<0?rest.length:before,0,row)
        rest.forEach((item,index)=>item.sortOrder=index)
      } else {
        if(req.method==='POST'){
          row={id:100+list.length,sortOrder:list.length,scenarioUsages:[]}
          list.push(row)
        }
        if(req.method==='DELETE')list.splice(list.indexOf(row),1)
        else Object.assign(row,body)
        if(section==='materials'){
          row.assetUrl=row.kind==='video'?'https://storage.yandexcloud.net/dndshare/fixtures/clip.webm':
            row.assetId?'https://dndshare.ru/api/storage/images/'+row.assetId:''
        }
        for(const [key,items] of Object.entries(catalog)){
          if(key==='scenes')continue
          for(const other of items){
            if(other===row)continue
            other.relations=(other.relations??[]).filter(link=>link.type!==type||link.id!==row.id)
            const link=row.relations?.find(r=>r.type===key.slice(0,-1)&&r.id===other.id)
            if(link&&req.method!=='DELETE')other.relations.push({type,id:row.id,note:link.note})
          }
        }
      }
      return reply(section==='materials'?row:{world,id:row.id})
    }
    if(p==='/sessions/table/presentation'){
      if(req.method==='PUT')refresh('/public/sessions/DEMO/presentation/events')
      if(req.method==='PUT')presentation={...body,revision:presentation.revision+1}
      return reply(presentation)
    }
    if(p==='/public/sessions/SHOW/presentation')return reply({...show,timers:[],serverTime:Date.now()})
    if(p==='/public/sessions/SHOW/encounter')return reply(tabletop)
    if(p==='/public/sessions/DEMO/presentation'&&presentation.mode==='material'&&presentation.materialId===44)
      return reply({...presentation,sessionName:party.session.name,timers:[],serverTime:Date.now(),
        material:{id:44,kind:'video',name:'Проверка',assetUrl:'https://storage.yandexcloud.net/dndshare/fixtures/clip.webm'}})
    if(p==='/public/sessions/DEMO/presentation')return reply({...presentation,sessionName:party.session.name,
      material:presentation.visible&&presentation.mode==='material'?materials.find(m=>m.id===presentation.materialId):null,timers:[]})
    if(p==='/sessions/table/timers')return reply({timers:[],serverTime:Date.now()})
    if(p==='/sessions/table/map-images'&&req.method==='POST') {
      const png=uploads.get(body.imageId)
      if(!png||!body.name||body.width<2||body.width>160)return reply({},400)
      const pixelWidth=png.readUInt32BE(16),pixelHeight=png.readUInt32BE(20)
      const cellPixels=pixelWidth/body.width
      flatMap={id:'flat',name:body.name,revision:1,document:{version:2,kind:'image',width:body.width,
        height:Math.max(2,Math.ceil(pixelHeight/cellPixels)),grid:{visible:true},zones:[],tiles:[],objects:[],areas:[],
        image:{id:body.imageId,pixelWidth,pixelHeight,cellPixels,offsetX:0,offsetY:0,url:'/api/sessions/table/map-images/flat'}},
        state:{fog:true,defaultVisibility:'hidden',tokens:[],objects:{},zones:{}}}
      return reply(flatMap,201)
    }
    if(flatMap&&(p==='/sessions/table/map-images/flat'||p==='/public/sessions/FLAT/map-images/flat')){
      res.writeHead(200,{'Content-Type':'image/png','Cache-Control':'no-store'})
      return res.end(uploads.get(flatMap.document.image.id))
    }
    if(flatMap&&p==='/public/sessions/FLAT/map'){
      const player=structuredClone(flatMap)
      player.document.image.url='/api/public/sessions/FLAT/map-images/flat'
      return reply({display:{visible:true,mapId:'flat'},map:player})
    }
    if(p==='/sessions/table/map-display'&&req.method==='PUT'){
      if(body.revision!==mapDisplay.revision||body.mapId!=='copy')return reply({},409)
      mapDisplay={...body,revision:mapDisplay.revision+1}
      refresh('/public/sessions/DEMO/map-events')
      refresh('/sessions/table/map-events')
      return reply(mapDisplay)
    }
    if(p==='/sessions/table/maps')return reply({maps:[sessionMap,flatMap].filter(Boolean),display:mapDisplay})
    if(p==='/sessions/table/global-maps'){
      if(req.method==='GET')return reply({maps:worlds})
      const {imageId,name}=body
      if(!uploads.has(imageId)||!name)return reply({},400)
      for(const row of worlds)row.current=false
      const world={id:'atlas'+imageId,revision:1,name,imageId,imageUrl:'/api/storage/images/'+imageId,current:true,routes:[]}
      worlds.push(world)
      return reply(world)
    }
    if(req.method==='PATCH' && (p==='/sessions/table/maps/copy'||p==='/sessions/table/maps/flat'||p.startsWith('/sessions/table/global-maps/'))){
      const target = p.endsWith('/copy')?sessionMap:p.endsWith('/flat')?flatMap:worlds.find(row=>row.id===p.split('/').pop())
      if(!target||target.revision!==body.baseVersion)return reply({},409)
      try { Object.assign(target,applyDocumentPatches(structuredClone(target),body.patches)) }
      catch { return reply({},400) }
      return reply({fromVersion:target.revision,version:++target.revision,mutationId:body.mutationId,patches:body.patches})
    }
    if(p==='/sessions/table/occurrences'){
      if(req.method==='POST'){
        const {number,name,date}=body
        if(occurrences.some(row=>row.number===number))return reply({},409)
        occurrences.push({number,name,date,id:13,sectionId:16,entryCount:0,changedAt:'2026-01-01T10:00:00Z'})
        journal.sections.push({id:16,occurrenceId:13,title:name,date,events:[]})
      }
      return reply({occurrences})
    }
    if(p==='/sessions/table/journal')return reply({journal,canEdit:true,canManage:true})
    if(p==='/journals/journal-a/settings'&&req.method==='PATCH') {
      journal.playersCanEdit=body.playersCanEdit
      return reply({journal,canEdit:true,canManage:true})
    }
    if(p==='/journals/journal-a/sections/16/entries'&&req.method==='POST'){
      if(body.expectedGraphRevision!==journal.graph.revision)return reply({},409)
      journal.sections[1].events.push({...body,id:92,changedAt:'2026-01-01T10:00:00Z'})
      journal.graph.revision++
      occurrences[1].entryCount++
      return reply({journal,canEdit:true,canManage:true})
    }
    if(p==='/sessions/table/graph-nodes/status'&&req.method==='PATCH'){
      const rows={chapters:graph.chapters,scenes:scenes.scenes}[body.level]
      for(const row of rows.filter(r=>body.ids.includes(r.id)))row.status=body.status
      return reply({},204)
    }
    if(p==='/sessions/table/graph-nodes/positions'&&req.method==='PATCH'){
      const rows={chapters:graph.chapters,scenes:scenes.scenes,blocks:blocks.items}[body.level]
      for(const point of body.positions){
        const node=rows.find(r=>r.id===point.id)
        if(!node)return reply({},404)
        node.positionX=point.x;node.positionY=point.y
      }
      return reply({},204)
    }
    if(p==='/sessions/table/chapters')return reply({chapters:[chapter]})
    if(p==='/sessions/table/events' && req.method==='POST') {
      if (!body.clientActionId || !['dice_roll','spell_used'].includes(body.type) || body.actorCharUuid!=='veiled' ||
          body.visibility!=='public')return reply({},400)
      if(body.type==='dice_roll' && !Number.isFinite(body.data?.result?.total))return reply({},400)
      if(body.type==='spell_used' && (!body.data?.savingThrow || body.data?.result))return reply({},400)
      if(!formulaEvents.has(body.clientActionId))formulaEvents.set(body.clientActionId,
        {...body,id:985+formulaEvents.size,authorUserId:7})
      return reply({event:formulaEvents.get(body.clientActionId)},201)
    }
    if(p==='/sessions/table/events')return reply({events:Array.from(formulaEvents.values())})
    if(p==='/maps/library/preview'&&thumbnail){
      res.writeHead(200,{'Content-Type':'image/png','Cache-Control':'no-store'})
      return res.end(thumbnail)
    }
    if(p==='/maps')return reply(url.searchParams.get('scope')==='catalogue'
      ? [{...map,id:'catalogue',owned:false,author:'Ирина',publishedAt:'2026-10-10',rating:4.5,ratingCount:2}] : [map])
    if(p==='/maps/ratings/catalogue'&&req.method==='PUT')return reply({rating:body.rating})
    if(p==='/public/sessions/DEMO/map')return reply({display:mapDisplay.visible?mapDisplay:{visible:true},map:{...map,id:mapDisplay.mapId||map.id,owned:false,
      document:{...map.document,zones:[{id:'room',cells:[],rects:[{x:2,y:1,width:5,height:7}]}]},
      state:{fog:true,defaultVisibility:'hidden',zones:{room:'visible'},objects:{},tokens:[{x:4.5,y:5.5,color:'#48dd87',size:1}]}}})
    if(p==='/maps/materials')return reply({...map,id:'materials',name:'Текстуры',document:{...map.document,
      width:10,height:6,tiles:[],grid:{visible:false},objects:textures.map(({id},index)=>({
        id:'box'+index,kind:'crate',modelId:id,x:3+index*4,y:3,scale:3.5,rotation:0}))}})
    for (const t of textures) if (p==='/maps/models/'+t.id+'/lod'&&url.searchParams.get('sha')===t.hash) {
      res.writeHead(200,{'Content-Type':'model/gltf-binary','Cache-Control':'no-store'})
      return res.end(t.bytes)
    }
    if(p==='/maps/models'||p==='/public/sessions/DEMO/map-models')return reply([
      {id:'arch',uuid:arch,tileType:'floor',width:1,height:1,name:'Арка',collectionName:'Зал',canStand:true,
        placementPoints:[{x:.5,y:.5,elevation:.12}],surfaceHeight:.12},
      {id:'study',uuid:box,tileType:'object',width:1,height:1,name:'Куб',maxHeight:1,
        lodUrl:'/api'+p+'/'+box+'/lod?sha='+digest,assetBytes:{lod:mesh.length}},
      ...(p==='/maps/models'?textures.map(t=>t.model):[])
    ])
    if((p==='/maps/models/'+box+'/lod'||p==='/public/sessions/DEMO/map-models/'+box+'/lod')&&url.searchParams.get('sha')===digest){
      res.writeHead(200,{'Content-Type':'model/gltf-binary','Cache-Control':'no-store'})
      return res.end(mesh)
    }
    if(p==='/maps/library' && req.method==='PATCH'){
      if(body.baseVersion!==map.revision)return reply({},409)
      try { Object.assign(map,applyDocumentPatches(structuredClone(map),body.patches)) }
      catch { return reply({},400) }
      return reply({fromVersion:map.revision,version:++map.revision,mutationId:body.mutationId,patches:body.patches})
    }
    if(p==='/maps/library')return reply(map)
    if(p==='/admin-panel/stats')return reply({users:5,characters:8,templates:3,baseItems:6,userItems:0,baseSuggests:1,logs:0})
    if(p==='/music/tracks')return reply({tracks:tunes})
    if(p==='/music/albums')return reply({albums})
    if(p==='/music/tags') {
      if(req.method==='POST'){tags.push({id:8,name:body.name});return reply(tags.at(-1))}
      return reply({tags})
    }
    if(p==='/sessions/table/music'){
      if(req.method==='PUT'){sound={...body,syncedAt:Date.now()};return reply({},204)}
      return reply({...sound,serverTime:Date.now()})
    }
    if(p==='/public/sessions/DEMO/presentation/music')return reply({...sound,enabled:presentation.broadcastMusic,
      trackUrl:sound.trackId?playUrl(sound.trackId):null,serverTime:Date.now()})
    if(p==='/music/albums/4/order'&&req.method==='PUT'){
      const ids=tunes.filter(t=>t.albumIds.includes(4)).map(t=>t.id)
      if(!Array.isArray(body.trackIds)||ids.length!==body.trackIds.length||!ids.every(id=>body.trackIds.includes(id)))return reply({},400)
      albumOrder=body.trackIds
      return reply({},204)
    }
    if(p.startsWith('/music/albums/')&&p.endsWith('/tracks')) {
      const albumId=Number(p.split('/')[3])
      if(req.method==='POST'){
        const track=tunes.find(t=>t.id===body.trackId)
        if(albumId!==4||!track)return reply({},400)
        track.albumIds.push(albumId)
        albums[1].trackCount++
        return reply({},204)
      }
      const tracks=tunes.filter(t=>t.albumIds.includes(albumId))
      if (albumId===4&&albumOrder.length) tracks.sort((a,b)=>albumOrder.indexOf(a.id)-albumOrder.indexOf(b.id))
      return reply({tracks})
    }
    if(p.includes('/music/tracks/')&&p.endsWith('/url'))return reply({url:playUrl(p.split('/').at(-2)),ttlSec:3600})
    reply({},404)
  }
  return {handle,requests}
}
