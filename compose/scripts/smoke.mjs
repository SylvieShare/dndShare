import {configureEquipmentSource} from './metrics-smoke.mjs'
import {configurePartySheet} from './fixture-party.mjs'
import {configureHeavySheet} from './fixture-heavy-sheet.mjs'
import {configureMetrics,configureStatMenu} from './fixture-stat.mjs'
import fs from 'node:fs'
import path from 'node:path'
import {fixtureServer} from './fixture-server.mjs'
import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
import {fileURLToPath} from 'node:url'
import {fixtureApi} from './fixture-api.mjs'
import {offlineMap} from './offline-map.mjs'
import {guestWizardSmoke} from './guest-wizard-smoke.mjs'
import {creationSmoke} from './creation-smoke.mjs'
import {choiceFixture,choiceSmoke} from './wizard-choices-smoke.mjs'
import {sheetSmoke} from './sheet-smoke.mjs'
import {printFixture,printLayout} from './print-layout.mjs'
import {wizardFixture} from './wizard-flow-smoke.mjs'
import {progressionFixture,trainingFixture,selectionFixture,healthFixture} from './level-up-smoke.mjs'
import {systemSmoke} from './systems-smoke.mjs'
import {collectionSmoke} from './collection-smoke.mjs'
import {recoverySmoke} from './recovery-smoke.mjs'
import {snapshotSmoke} from './snapshot-smoke.mjs'
import {timerWindowsSmoke} from './timer-windows-smoke.mjs'
import {priorSessionSmoke} from './prior-session-smoke.mjs'
import {priorWizardSmoke} from './prior-wizard-smoke.mjs'
import {recoveryLockSmoke} from './recovery-lock-smoke.mjs'
import {pickerFixture,cataloguePickerSmoke} from './catalogue-picker-smoke.mjs'
import {groupFixture,handbookGroupsSmoke} from './handbook-groups-smoke.mjs'
import {sheetEngineSmoke,sheetRecoverySmoke} from './sheet-engine-smoke.mjs'
import {statSmoke} from './stat-smoke.mjs'
import {spellSmoke} from './spell-smoke.mjs'
import {rerollSmoke} from './reroll-smoke.mjs'
import {equipmentSmoke} from './equipment-smoke.mjs'
import {effectsSmoke} from './effects-smoke.mjs'
import {rollSmoke} from './roll-smoke.mjs'
import {configureRichRolls,configureNoteRoll,noteRollEditorSmoke} from './rich-roll-smoke.mjs'
import {diarySmoke} from './diary-smoke.mjs'
import {specialWeaponSmoke} from './special-weapon-smoke.mjs'
import {stockEditorSmoke} from './stock-editor-smoke.mjs'
import {choiceEditorSmoke} from './choice-editor-smoke.mjs'
import {combatEditorSmoke} from './combat-editor-smoke.mjs'
import {progressionSmoke} from './progression-smoke.mjs'
import {actionLinksSmoke} from './action-links-smoke.mjs'
import {catalogueRowsSmoke} from './catalogue-rows-smoke.mjs'
import {catalogueImagesSmoke} from './catalogue-images-smoke.mjs'
import {formulaSmoke} from './formula-smoke.mjs'
import {catalogueRecordSmoke} from './catalogue-record-smoke.mjs'
import {creationRetrySmoke} from './creation-retry-smoke.mjs'
import {dictionarySvgSmoke} from './dictionary-svg-smoke.mjs'
import {catalogueSmoke,dictionarySmoke} from './catalogue-smoke.mjs'
import {guideSmoke} from './guide-smoke.mjs'
import {adminSmoke} from './admin-smoke.mjs'
import {musicSmoke} from './music-smoke.mjs'
import {atlasSmoke} from './atlas-smoke.mjs'
import {glassSmoke} from './glass-smoke.mjs'
import {groundSmoke} from './ground-smoke.mjs'
import {normalSmoke} from './normal-smoke.mjs'
import {textureSmoke} from './texture-smoke.mjs'
import {dndControlsSmoke} from './dnd-controls-smoke.mjs'
import {resourcesSmoke} from './resources-smoke.mjs'
import {featsSmoke} from './feats-smoke.mjs'
import {abilitiesSmoke} from './abilities-smoke.mjs'
import {queueSmoke} from './queue-smoke.mjs'
import {structureSmoke} from './structure-smoke.mjs'
import {configureSpellComponents,spellComponentsSmoke} from './spell-components-smoke.mjs'
import {partySmoke} from './party-smoke.mjs'
import {searchSmoke} from './search-smoke.mjs'
import {roomsSmoke} from './rooms-smoke.mjs'
import {configureRedRoles,redRoleSmoke,configureRedChecks,redCheckSmoke} from './red-roles-smoke.mjs'
import {configureRedImplants,redImplantsSmoke} from './red-implants-smoke.mjs'
import {configureRedWeapon,redWeaponSmoke} from './red-weapon-smoke.mjs'
import {configureRedDamage,redDamageSmoke} from './red-damage-smoke.mjs'
import {redSurfaceSmoke} from './red-surface-smoke.mjs'
import {redSmoke} from './red-smoke.mjs'
import {displaySmoke} from './display-smoke.mjs'
import {cameraSmoke} from './camera-smoke.mjs'
import {imageMapSmoke} from './image-map-smoke.mjs'
import {sceneProfile} from './scene-profile.mjs'
import {mapPeers} from './map-peers-smoke.mjs'
import {vampireSmoke} from './vampire-smoke.mjs'
import {previewSmoke} from './preview-smoke.mjs'
import {chronicleSmoke,redAcidEvent,saveEvent,filterEvents,chronicleFiltersSmoke} from './chronicle-smoke.mjs'
import {sequenceSmoke} from './sequence-smoke.mjs'
import {gallerySmoke} from './gallery-smoke.mjs'
import {tabletSmoke} from './tablet-smoke.mjs'
import {decalsSmoke} from './decals-smoke.mjs'
import {editorSmoke} from './editor-smoke.mjs'
import {sceneSmoke} from './scene-smoke.mjs'
import {reconnectSmoke} from './reconnect-smoke.mjs'
import {storyMotionSmoke} from './story-motion-smoke.mjs'
import {storyBlocksSmoke} from './story-blocks-smoke.mjs'
import {configurePublicHealth} from './master-sheet-smoke.mjs'
import {configureMultiBlockHandbook} from './handbook-offline-smoke.mjs'
import {rosterArtFixture,rosterArtSmoke} from './roster-art-smoke.mjs'
import {defenseFixture,participantDefensesSmoke} from './participant-defenses-smoke.mjs'
import {potionsSmoke} from './potions-smoke.mjs'
import {materialsSmoke} from './materials-smoke.mjs'
import {worldSmoke} from './world-smoke.mjs'
import {configureWorldReference,worldReference} from './world-reference.mjs'
import {configureWorldNavigation,worldNavigationSmoke} from './world-navigation-smoke.mjs'
import {worldSceneSmoke} from './world-scene-smoke.mjs'
import {sessionSmoke} from './session-smoke.mjs'

// A single PowerShell string splatted as @flags becomes one argument per
// character. Never silently run an unrelated smoke profile in that case.
assert.ok(!process.argv.slice(2).includes('-'),'Split smoke option: pass each flag as a complete argument')
if(process.argv.includes('--search'))
  assert.ok(process.argv.includes('--signed-in'),
    'Expected --signed-in for --search. Use --search-controls for the guest fixture.')
if(process.argv.includes('--portrait-edit')||process.argv.includes('--appearance-edit'))
  assert.ok(process.argv.includes('--signed-in') && (process.argv.includes('--dev')||process.argv.includes('--focused')) &&
    !(process.argv.includes('--portrait-edit') && process.argv.includes('--appearance-edit')),
    'Expected --signed-in with --dev or --focused and one personality scenario')
if(process.argv.includes('--reference-retry')||process.argv.includes('--reference-race'))
  assert.ok(process.argv.includes('--world-reference') && !(process.argv.includes('--reference-retry')&&process.argv.includes('--reference-race')),
    'Expected --world-reference with one reference case')
if(process.argv.includes('--world-image'))
  assert.ok(process.argv.includes('--signed-in') && (process.argv.includes('--dev')||process.argv.includes('--focused')),
    'Expected --signed-in and --dev or --focused for world images')
if(process.argv.includes('--portrait-double-reload'))
  assert.ok(process.argv.includes('--portrait-interrupted'),'Expected --portrait-interrupted')
if(process.argv.includes('--portrait-interrupted'))
  assert.ok(process.argv.includes('--portrait-edit') && !process.argv.includes('--appearance-edit'),
    'Expected --portrait-edit --portrait-interrupted')
if(process.argv.includes('--prior-red-roll'))
  assert.ok(['--dev','--signed-in','--recovery'].every(flag=>process.argv.includes(flag)),
    'Expected --dev --signed-in --recovery --prior-red-roll')
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const output = path.join(root,'build/smoke')
const chronicle=process.argv.includes('--signed-in') && process.argv.includes('--chronicle')
const offlineHandbook = process.argv.includes('--offline-handbook')
const historyStream=process.argv.includes('--chronicle-long')?{connections:[]}:null
const redAcid=process.argv.includes('--red-impact')
const historyEvents=redAcid?[redAcidEvent()]:chronicle?[saveEvent]:process.argv.includes('--chronicle-filters')?filterEvents():[]
let slotActor
const lostPortrait=process.argv.includes('--portrait-interrupted')
  ?{commit:Promise.withResolvers(),release:Promise.withResolvers()}:null
const api = fixtureApi(process.argv.includes('--signed-in'),{
  beforeSheetReceipt:lostPortrait?async (key,receipt)=>{
    if(key!=='hero'||!receipt.patches.some(p=>p.path.join('.')==='values.ava'))return
    lostPortrait.commit.resolve(receipt)
    // Keep the accepted reply in flight until navigation cancels it. Closing
    // the socket first can trigger a transparent browser transport retry.
    await lostPortrait.release.promise
    return 'disconnect'
  }:undefined,
  chronicle:historyEvents,historyStream,
  thumbnail:process.argv.includes('--cover') ? fs.readFileSync(path.join(root,'shared/build/generated/dndArtwork/drawable/character_placeholder.png')) : undefined,
  revokeResource:process.argv.includes('--resource-revoked'),
  recordSheetEvents:redAcid || process.argv.includes('--dawn') || process.argv.includes('--inventory-events') || process.argv.includes('--resource-events'),
  configure: process.argv.includes('--metrics') ? configureMetrics : process.argv.includes('--red-checks') ? configureRedChecks : (process.argv.includes('--red-roles') || process.argv.includes('--red-records')) ? configureRedRoles : redAcid ? data=>{ Object.assign(data.party.session,{systemName:'Cyberpunk',sourceVersionId:4}) } : process.argv.includes('--red-implants') ? configureRedImplants : process.argv.includes('--red-weapon') ? configureRedWeapon : process.argv.includes('--red-damage') ? configureRedDamage : process.argv.includes('--print-layout') ? printFixture : process.argv.includes('--heavy-sheet') ? configureHeavySheet : process.argv.includes('--stats') ? configureStatMenu : (process.argv.includes('--stock') || process.argv.includes('--stock-wide')) ? data=>{ data.party.session.sourceVersionId=1 } : process.argv.includes('--chat-pair') ? data=>{
    data.mailRoom.participants.push({charUuid:'guide',charId:35,data:{values:{name:'Марек'}},canOpenSheet:false})
    data.offers.length=0
  } : process.argv.includes('--dictionary') ? data=>{
    if(process.argv.includes('--curator'))data.user.roles.push('HANDBOOK_ADMIN')
    data.dictionaryTypes=[{id:1,name:'Языки',countItems:2,color:'#71bbd0'},
      {id:3,name:'Владения',iconImageUrl:'/api/storage/images/9200',coverImageUrl:'/api/storage/images/9201',countItems:1}]
    data.glossary.push({id:28,typeId:1,value:'Лесной',code:'sylvan',color:'#87cb91',
      svg:'<svg viewBox="0 0 24 24"><path d="M12 2 L22 14 L12 22 L2 14 Z"/></svg>',desc:'Язык лесных народов.'})
    data.uploads.set(9200,fs.readFileSync(path.join(root,'shared/artwork/character_placeholder.png')))
    data.uploads.set(9201,fs.readFileSync(path.join(root,'decals/rune.png')))
  } : process.argv.includes('--catalogue-picker') ? pickerFixture : process.argv.includes('--equipment') ? data=>{
    data.types.push({id:1,name:'Оружие',parentTypeId:2},{id:19,name:'Магические предметы',fields:[
      {key:'activation',name:'Активация',type:'string',group:true},
      {key:'attunement',name:'Настройка',filter:true,filter_values:['required','none'],
        filter_labels:{required:'Требуется',none:'Не требуется'}},
    ]})
  } : process.argv.includes('--handbook-groups') ? groupFixture : process.argv.includes('--spell-components') ? configureSpellComponents
  : process.argv.includes('--world-navigation') ? configureWorldNavigation : process.argv.includes('--world-links') ? data=>{
    Object.assign(data.world.locations.find(row=>row.id===41),{imageId:4101,imageUrl:'/api/storage/images/4101'})
  } : process.argv.includes('--world-reference') ? configureWorldReference : process.argv.includes('--world-scene') ? data=>{
    Object.assign(data.blocks.items[0],{title:'Смотрительница',type:'npc',data:{referenceId:53}})
  } : process.argv.includes('--story-graph') ? data=>{
    data.graph.chapters[1].positionX=410
    data.graph.chapters.push({id:3,arcId:5,status:'draft',number:'3',name:'Кладовая',positionX:20,positionY:320})
  } : process.argv.includes('--initiative-red') ? data=>{
    data.skye.data.values.roles[0].choices.initiative=2
    Object.assign(data.party.session,{systemName:'Cyberpunk',systemId:3,rulesVersion:'RED',sourceVersionId:4})
    data.party.participants=[{charId:42,charUuid:'skye',role:'Игрок',canOpenSheet:true,data:data.skye.data}]
    data.battle.data.combatants[0].initiative=null
    data.battle.data.combatants[0].override.redStats={REF:6}
  } : process.argv.includes('--initiative') ? data=>{
    data.hero.data.values.initiative={base:2,bonuses:[],use_dex:true}
    data.battle.data.combatants[0].initiative=null
    data.battle.data.combatants[0].override.dex=14
  } : ['--encounter-order','--initiative-editor'].some(flag=>process.argv.includes(flag)) ? data=>{
    data.battle.data={active:true,round:3,turnIndex:1,reserveTabs:[{id:'pack',name:'Стая'}],combatants:[
      ...['Грифон','Волк','Лиса'].map((name,i)=>({uid:'actor-'+i,type:'npc',position:'combat',initiative:i?12:19,
        tieBreak:i,override:{name,hp:18},hpCurrent:15,hpTemp:0,side:'enemy'})),
      {uid:'retired',type:'npc',position:'dead',defeatedOnScene:true,initiative:8,override:{name:'Тень',hp:6},hpCurrent:0}
    ]}
    data.tabletop.combatants[0].states=[{name:'Ярость',color:'#fac063'},{name:'Покров',color:'#67c48f'}]
  } : process.argv.includes('--experience') ? data=>{
    data.hero.data.values.lvl.exp=10
    data.hero.userId=8
    const ally=structuredClone(data.hero)
    Object.assign(ally,{uuid:'companion',id:931,userId:9})
    ally.data.values.name='Спутник'
    ally.data.values.lvl.exp=19
    data.heroes.set(ally.uuid,ally)
    data.party.participants=[data.hero,ally].map(hero=>({charId:hero.id,charUuid:hero.uuid,version:hero.version,
      role:'Игрок',canOpenSheet:true,data:hero.data}))
  } : process.argv.includes('--npc-effects') ? data=>{
    data.party.session.sourceVersionId=1
    data.items.find(item=>item.id===190).data={ongoing_damage:{
      dice_count:2,dice:'d6',damage_type:3,save_ability:2,save_dc:1,decrease_on_save:1}}
    Object.assign(data.battle.data,{active:true,round:2})
    const row=data.battle.data.combatants[0]
    row.override.saving_throws={dex:5}
    Object.assign(row,{position:'combat',states:[191],effectInstances:[
      {uid:'first',effect_id:190,params:{},duration:{kind:'rounds',value:3},source:{label:'Аделина'}},
      {uid:'second',effect_id:190,params:{},duration:{kind:'until_rest'}}
    ]})
  } : process.argv.includes('--encounter-statuses') ? data=>{
    data.party.session.sourceVersionId=1
    data.hero.data.values.states=[{uid:'party-cover',effect_id:190,params:{level:2},duration:{kind:'rounds',value:3},source:{kind:'manual'}}]
    Object.assign(data.items.find(item=>item.id===190).data,{level:1,max_level:4,polarity:'positive'})
    Object.assign(data.battle.data,{active:true,round:2})
    Object.assign(data.battle.data.combatants[0],{position:'combat',states:[191],effectInstances:[
      {uid:'first',effect_id:190,params:{level:2},duration:{kind:'rounds',value:3},concentration:true,source:{label:'Аделина'}},
      {uid:'second',effect_id:190,params:{level:1},duration:{kind:'until_rest'}}
    ]})
  } : process.argv.includes('--challenge') ? data=>{
    data.battle.data.combatants[0].override.dex=14
    data.battle.data.combatants[0].override.saving_throws={dex:5}
    if(process.argv.includes('--modern-exhaustion')){
      Object.assign(data.party.participants[0],{sourceVersion:'2024',sourceVersionId:2})
      data.hero.data.values.exhaustion={level:9,max:10}
      data.hero.data.values.DEX={value:14}
    }
  } : process.argv.includes('--roster-art') ? rosterArtFixture : process.argv.includes('--reserves') ? data=>{
    data.battle.data.reserveTabs=[{id:'wolves',name:'Стая'}]
    data.battle.data.combatants.push({uid:'wolf',type:'npc',position:'reserve',reserveTabId:'wolves',initiative:17,
      override:{name:'Волк',hp:14},hpCurrent:10,hpTemp:3,side:'enemy',tieBreak:2})
  } : process.argv.includes('--serve') && process.argv.includes('--impact-replay') ? data=>{
    data.interruptImpact=true
  } : process.argv.includes('--manual-npc') ? data=>{
    if(process.argv.includes('--npc-red'))Object.assign(data.party.session,{systemName:'Cyberpunk',systemId:3})
    data.tutorials.push(...data.tutorials.filter(t=>t.flowId==='session-dm'&&t.sourceKey==='source:1')
      .map(t=>({...t,sourceKey:'source:3'})))
    if(process.argv.includes('--npc-red'))data.party.session.sourceVersionId=3
    else delete data.party.session.sourceVersionId
    Object.assign(data.battle.data.combatants[0],{position:'combat',override:{name:'Страж',hp:12,ac:17}})
    if(process.argv.includes('--group-vitals')){
      configureRedDamage(data)
      const values=data.runner.data.values
      values.health.current=27
      values.inventory.entries.find(entry=>entry.uid==='armor').ablation={body:2}
      values.cyberware.installations.find(entry=>entry.uid==='skin').ablation={head:1}
      Object.assign(data.party.participants[0],{templateName:'CYBERPUNK_RED',data:data.runner.data})
      Object.assign(data.battle.data.combatants[0].override,{redArmor:{body:5,head:3},redStats:{REF:6}})
      data.battle.data.combatants[0].hpTemp=0
      data.redTargets=true
    }
  } : process.argv.includes('--participant-defenses') ? defenseFixture : process.argv.includes('--encounter-health') ? data=>{
    data.hero.userId=8
    Object.assign(data.battle.data.combatants[0],{position:'combat',reserveTabId:'wolves',hpDsFailure:2})
    Object.assign(data.battle.data,{active:true,round:2})
    data.battle.data.combatants.push({uid:'npc-2',type:'npc',position:'combat',initiative:7,
      override:{name:'Дозорный',hp:14},hpCurrent:10,hpTemp:0,side:'enemy',tieBreak:2})
  } : process.argv.includes('--master-pair') ? data=>{
    const alt=process.argv.includes('--master-red')?data.runner:process.argv.includes('--master-v20')?data.heroes.get('night'):null
    configurePartySheet(data,alt)
    data.playerSheet=process.argv.includes('--serve') && process.argv.includes('--sheet-player')
    if(process.argv.includes('--master-turns')){
      assert.equal(alt,data.runner)
      data.tutorials.push({flowId:'session-dm',sourceKey:'source:3',device:'mobile',revision:57,status:'dismissed'})
      data.turns=true
      data.hero.data.values.health={current:18,conditions:[{uid:'prone',key:'prone',name:'Лёжа',duration:'До прекращения'}],injuries:[]}
      Object.assign(data.show,{mode:'combat',visible:true,showHealth:true,healthDisplay:'numbers',displayScale:100})
      Object.assign(data.battle.data,{active:true,round:2,combatants:[
        {uid:'p-27',type:'player',charId:27,charUuid:'hero',position:'combat',initiative:14,tieBreak:1},
        {uid:'wolf',type:'npc',position:'combat',initiative:11,override:{name:'Волк',hp:12},hpCurrent:12,tieBreak:2}
      ]})
    }
    if(process.argv.includes('--master-vitals')){
      if(alt===data.runner){
        data.tutorials.push({flowId:'session-dm',sourceKey:'source:3',device:'mobile',revision:57,status:'dismissed'})
        data.hero.data.values.health={current:0,deathSavePenalty:2,dead:!process.argv.includes('--master-death'),injuries:[],conditions:[]}
      } else {
        Object.assign(data.hero.data.values.hp,{current:0,temp:2,ds_success:1,ds_failure:2})
      }
      data.battle.data.combatants=[{uid:'p-27',type:'player',charId:27,charUuid:'hero',position:'combat',initiative:14,tieBreak:1}]
      Object.assign(data.battle.data,{active:true,round:2})
      if(process.argv.includes('--master-return')){
        Object.assign(data.battle.data.combatants[0],{position:'dead',defeatedOnScene:true})
        data.battle.data.combatants.push({uid:'wolf',type:'npc',position:'combat',initiative:11,
          override:{name:'Волк',hp:12},hpCurrent:12,tieBreak:2})
      }
    }
  } : process.argv.includes('--note-red') || process.argv.includes('--note-v20') ? data=>{
    const red=process.argv.includes('--note-red')
    configurePartySheet(data,red?data.runner:data.heroes.get('night'))
    data.playerSheet=true
    configureNoteRoll(data,red?'red':'v20')
  } : ['--rich-roll','--effects','--reroll','--dnd-controls','--potions'].some(flag=>process.argv.includes(flag)) ? data=>{
    // Keep /sessions, the live snapshot and the owner of the tested sheet consistent.
    if(process.argv.includes('--rich-roll'))configureRichRolls(data)
    const sheet=process.argv.includes('--reroll')?data.lucky:process.argv.includes('--dnd-controls')?data.challenge:
      process.argv.includes('--potions')?data.elixir:data.veiled
    const self={charId:sheet.id,charUuid:sheet.uuid,role:'Игрок',canOpenSheet:true,data:sheet.data}
    if(sheet===data.elixir)data.party.participants.unshift(self)
    else Object.assign(data.party,{myRole:'player',myCharUuid:sheet.uuid,participants:[self]})
  }
    : process.argv.includes('--rich-insertions') ? data=>{
    data.hero.data.values.actions[0].description='<p>Взять <a href="/handbook/item/12">Посох</a>, '+
      'вернуть <strong><a href="/handbook/item/54">Посох</a></strong> в зал</p>'
  } : process.argv.includes('--rich-keyboard') ? data=>{
    data.hero.data.values.actions.push({
      uid:'legacy-text',title:'Прочитать записку',action_type:'free',
      description:'<p dir="ltr">Старая записка · <a href="/handbook/item/54">Посох</a></p><p>Удалить пометку</p>',
    })
  } : process.argv.includes('--party-peers') ? data=>{
    data.hero.userId=8
    data.hero.publicVisible=false
    data.livePeers=true
  } : process.argv.includes('--revoke-viewer') ? data=>{
    data.hero.userId=8
    data.hero.publicVisible=true
    data.revokeViewer=true
  } : process.argv.includes('--master-sheet') ? data=>configurePublicHealth(data,process.argv.includes('--public-health'),process.argv.includes('--long-health'))
    : process.argv.includes('--spell-creation') ? data=>{
    data.spark.name='Чудо-ягоды'
    data.items.push({...data.items[0],id:902,typeId:10,name:'Волшебная ягода',data:{}})
    data.spark.data.concentration=false
    data.spark.data.item_creation=[{title:'Путевой запас',key:'rations',choose_count:true,
      condition:'Нужен мешочек.',outputs:[{item:902,count:3,duration:{kind:'hours',value:8}}]}]
  } : process.argv.includes('--group-cast') || process.argv.includes('--spells') || process.argv.includes('--slot-refresh') ? data=>{
    if(process.argv.includes('--slot-refresh')){
      slotActor=data.hero
      const book=slotActor.data.values.spells
      book.tabs[0].spells=book.tabs[0].spells.filter(row=>row.key==='spark')
      book.slot_pools.short_rest=[{level:1,total:1,used:0}]
    }
    const group=process.argv.includes('--group-cast')
    data.spark.data.status_effects=[{key:'light',effect:{id:190,name:'Покров'},apply_on:'cast',
      condition:group?'Цель видит источник света.':''}]
    data.spark.data.application_targets=group?{count:3,per_slot:1}:{self_only:true}
    data.party.myRole='player'
    data.party.myCharUuid='hero'
    if(group) data.party.participants.push(...['Мирра','Астра'].map((name,i)=>({
      charId:60+i,charUuid:'peer-'+i,role:'Игрок',data:{values:{name}}
    })))
  } : process.argv.includes('--dawn') ? data=>{
    const values=data.hero.data.values
    values.abilities_story=[{id:179,count:3,resource_version:1}]
    data.items.find(row=>row.id===179).data.dawn_recovery.formula='1d4+1'
    const rule={resource_key:'sun',dice:'d20',failure_max:20,consequence:'lose_magic'}
    data.items.push({...data.items[3],typeId:19,id:879,name:'Янтарь',data:{
      attunement:'none',activation:'carried',last_charge:rule,
      use_resources:[{key:'sun',title:'Сияние',max_use:2,activation:'carried',dawn_recovery:{mode:'full'}}],
      confirmed_uses:[{key:'flash',title:'Вспышка',resource_key:'sun',resource_cost:1,confirm_label:'Свет',activation:'carried',cooldown_dawns:1}]}})
    values.items={equipped:[],sections:[{id:'pouch',name:'Сумка',slots:{amber:0},items:[
      {uid:'amber',item_id:879,count:1,params:{magic:{resource_counts:{sun:0},use_cooldowns:{flash:1},
        last_charge_check:{id:'check-amber',status:'pending',rule,source_name:'Янтарь'}}}}]}]}
  } : process.argv.includes('--sheet-transfer') ? data=>{
    data.courier.data.values.weapon=[{uid:'blade',item_id:232,proficient:true,params:{magic_bonus:1}}]
  } : (process.argv.includes('--coins') || process.argv.includes('--exchange-pair') || process.argv.includes('--round-pair')) ? data=>{
    data.exchangePeers=process.argv.includes('--exchange-pair') || process.argv.includes('--round-pair')
    data.courier.data.values.money={order:[72],amounts:{72:4000000001}}
    data.reviewSuggests={17:[{id:15,typeId:17,value:'Драгоценные камни'},{id:72,typeId:17,value:'Кроны',color:'#ffca59'}]}
  } : process.argv.includes('--inventory-events') ? data=>{
    data.hero.data.values.items={equipped:[],sections:[{id:'bag',name:'Сумка',slots:{torch:0,rope:1},
      items:[{uid:'torch',name:'Факел',count:3},{uid:'rope',name:'Верёвка',count:2}]}]}
  } : process.argv.includes('--spell-charge') ? ({hero,items})=>{
    items.push({...items.find(item=>item.id===231),id:980,name:'Знак луны',data:{
      attunement:'none',activation:'equipped',granted_spells:[{spell:53,ability:5,slotless:true}],
      use_resources:[{key:'moon',title:'Лунное сияние',max_use:4}],
      feature_actions:[{key:'light',title:'Волшебная рука',action_type:'action',
        resource_item_id:980,resource_key:'moon',resource_cost:2}],
    }})
    const values=hero.data.values
    values.actions=[]
    values.items.equipped=['first','second'].map((uid,i)=>({uid,item_id:980,count:1,
      params:{magic:{resource_counts:{moon:i?2:4}}}}))
    values.spells.tabs=[]
    values.spells.grants=values.items.equipped.map(({uid})=>({id:53,key:'magic_item:980:'+uid+':spell:53',
      casting_ability:5,slotless:true,source:{kind:'magic_item',item_id:980,entry_key:uid,label:'Знак луны'}}))
  } : process.argv.includes('--grant-visibility') ? ({hero,items})=>{
    items.push({...items.find(item=>item.id===231),id:980,name:'Знак луны',data:{
      attunement:'required',activation:'equipped',granted_spells:[{spell:96,ability:5},{spell:53,ability:5}],
    }})
    const values=hero.data.values
    values.items.equipped=[{uid:'moon',item_id:980,count:1,params:{magic:{attuned:false}}}]
    values.spells.tabs[0].spells=values.spells.tabs[0].spells.filter(row=>row.id===53)
    values.spells.grants=[53,96].map(id=>({id,key:'magic_item:980:moon:spell:'+id,casting_ability:5,
      source:{kind:'magic_item',item_id:980,entry_key:'moon',label:'Знак луны'}}))
  } : process.argv.includes('--equipment-source') ? configureEquipmentSource : process.argv.includes('--rest-dice') ? ({hero})=>{
    hero.data.values.hp={current:28,max:29,temp:2,hitDice:[{die:'d8',total:2,used:0},{die:'d10',total:2,used:2}]}
    hero.data.values.CON={value:14}
  } : process.argv.includes('--v20-mixed') ? ({heroes})=>{
    const values=heroes.get('night').data.values
    values.disciplines=['legacy',{name:'Тень',value:3,source:'import'},null,{future:42},{},['tail']]
    values.backgrounds={unknown:'retain'}
    values.health=['legacy','lethal',null,{custom:42},'','','','extra']
    values.blood_pool={max:20,current:{unknown:1}}
    values.strength={custom:'preserve'}
  } : process.argv.includes('--mixed-magic') ? ({hero})=>{
    const book=hero.data.values.spells
    book.tabs=[null,...book.tabs,'archive']
    book.slot_pools.long_rest=[null,{level:1,total:4,used:2,extra:17},'legacy',{future:true},
      {level:2,total:1,used:1},{level:2,total:3,used:1}]
    book.slot_pools.short_rest=[{level:3,total:2,used:1}]
  } : process.argv.includes('--mixed-rows') ? ({hero})=>{
    const values=hero.data.values
    values.resources=[null,{title:'Печати',value:3,total:4,extra:23},{future:[1,2]},'legacy',
      {title:'Руны',total:3,value:1},{value:{formula:'new'}}]
    values.resource_visibility=['legacy']
    values.defenses=[null,{kind:'resistance',damage_type:5,extra:12},{future:15}]
    values.proficiencies={'Доспехи':[null,'Кожа',{future:true},['extension'],{title:'Латы',book:7}]}
    values.actions=[]
  } : process.argv.includes('--resource-events') || process.argv.includes('--resource-revoked') ? data=>{
    Object.assign(data.hero.data.values,structuredClone(data.rested.data.values))
    data.hero.data.values.spells.slot_pools.short_rest=[{level:2,total:2,used:1}]
  } : process.argv.includes('--wizard-flow') ? wizardFixture
    : process.argv.includes('--level-health') ? healthFixture
    : process.argv.includes('--level-set') ? selectionFixture
    : process.argv.includes('--level-training') ? trainingFixture
    : process.argv.includes('--level-magic') ? progressionFixture : process.argv.includes('--wizard-choices') ? choiceFixture : offlineHandbook ? configureMultiBlockHandbook : undefined,
})
const serve = process.argv.includes('--serve')
const server = fixtureServer(serve && process.argv.includes('--slow-sheet') ? {
  handle(req,res){
    if(req.method!=='GET'||req.url!=='/api/char/cold-runner')return api.handle(req,res)
    const timer=setTimeout(()=>api.handle(req,res),3500)
    res.once('close',()=>clearTimeout(timer))
  }
}:api,{spaEntries:process.argv.includes('--sheet-keyboard')?['/char/hero']:[]})
await new Promise(r=>server.listen(serve?18645:0,'127.0.0.1',r))
if (serve) {
  console.log('Fixture API on http://127.0.0.1:18645')
} else {
  try { await check() } finally { server.closeAllConnections();server.close() }
}

async function check(){
  const require=createRequire(import.meta.url)
  const {chromium,firefox,webkit} = require('playwright')
  const engine=['--drawer-check','--sheet-keyboard','--edition-race','--rolls','--portrait-edit','--appearance-edit','--display-privacy','--display-reconnect','--world-image','--world-reference','--timer-create','--offline-handbook','--public-health','--interrupt-draft','--prior-preferences','--prior-session','--world-navigation','--combat-routes','--inventory-grid'].some(flag=>process.argv.includes(flag))
    ? process.env.DND_TEST_ENGINE||'chromium' : 'chromium'
  assert.ok(['chromium','firefox','webkit'].includes(engine))
  if(process.argv.includes('--rolls'))console.log('Roll feedback engine',engine)
  const browser=await {chromium,firefox,webkit}[engine].launch(engine==='chromium'?{
    executablePath:process.env.DND_TEST_CHROMIUM||undefined,args:['--enable-unsafe-swiftshader']
  }:{})
  try {
    fs.mkdirSync(output,{recursive:true})
    const errors=[]
    const context=await browser.newContext({locale:'ru-RU',viewport:{width:412,height:915}})
    const page=await context.newPage()
    page.on('pageerror',err=>{
      if(process.argv.includes('--drawer-check')||process.argv.includes('--portrait-edit'))console.error(page.url(),err.stack?.slice(0,2400))
      errors.push(err.message)
    })
    // Install Chromium's file chooser interception before the first navigation and retain it across reloads.
    page.on('filechooser',()=>{})
    page.on('response', r=>{if(r.status()>=400 && !r.url().endsWith('favicon.ico')) errors.push(r.status()+' '+r.url())})
    const url='http://127.0.0.1:'+server.address().port+'/'
    if (process.argv.includes('--spell-components')) {
      assert.ok(process.argv.includes('--dev') && process.argv.includes('--signed-in'))
      await page.setViewportSize({width:390,height:915})
      await spellComponentsSmoke(page,url.slice(0,-1),
        label=>page.screenshot({path:path.join(output,'spell-components-'+label+'.png')}),api.requests)
      assert.deepEqual(errors,[])
      console.log('Verified spell components and explicit material costs')
      return
    }
    if (process.argv.includes('--sheet-keyboard')) {
      assert.ok(process.argv.includes('--signed-in') && process.argv.includes('--dev'))
      const {sheetKeyboardSmoke}=await import('./sheet-keyboard-smoke.mjs')
      await page.setViewportSize({width:390,height:915})
      await page.goto(url+'char/hero')
      await sheetKeyboardSmoke(page,label=>page.screenshot({path:path.join(output,engine+'-sheet-keyboard-'+label+'.png')}))
      assert.deepEqual(errors,[])
      assert.ok(!api.requests.some(r=>/^(PUT|POST|DELETE|PATCH) \/char\//.test(r)))
      console.log('Sheet keyboard and control labels verified',engine)
      return
    }
    if (process.argv.includes('--sheet-art')) {
      assert.ok(process.argv.includes('--signed-in'))
      const {sheetArtSmoke}=await import('./sheet-art-smoke.mjs')
      await sheetArtSmoke(browser,url,output)
      return
    }
    if (process.argv.includes('--timer-create')) {
      assert.ok(process.argv.includes('--signed-in'))
      const {timerCreate}=await import('./timer-create.mjs')
      await timerCreate(page,url,output,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--world-reference')) {
      assert.ok(process.argv.includes('--signed-in'))
      await worldReference(page,url,output,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--display-privacy')) {
      const {displayPrivacy}=await import('./display-privacy.mjs')
      await displayPrivacy(browser,url,output)
      return
    }
    if (process.argv.includes('--display-reconnect')) {
      const {displayReconnectSmoke}=await import('./display-reconnect-smoke.mjs')
      await displayReconnectSmoke(browser,url,output)
      return
    }
    if (process.argv.includes('--prior-preferences')) {
      assert(!process.argv.includes('--signed-in'))
      await page.addInitScript(()=>{
        if(location.hostname!=='127.0.0.1'||sessionStorage.seeded)return
        sessionStorage.seeded='yes'
        localStorage.setItem('dndshare.gameContext.sourceVersionId','2')
        localStorage.setItem('dndshare.handbook.contentSourceIds','[1,1,77]')
      })
    }
    if (process.argv.includes('--engine-recovery')) {
      // Only the loader runs here. App prefetch and the offline cache must not mask a failed download.
      await page.route(url,r=>r.fulfill({contentType:'text/html',body:'<script src="sheet-loader.js"></script>'}))
      await page.goto(url)
      await sheetRecoverySmoke(page,url)
      assert.deepEqual(errors,['503 '+url+'sheet.wasm'])
      return
    }
    const capture=async (name,ms=850)=>{
      await page.waitForTimeout(ms)
      await page.screenshot({path:path.join(output,name+'.png')})
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--icon-cache')) {
      const {iconCacheSmoke}=await import('./icon-cache-smoke.mjs')
      await iconCacheSmoke(page,url,capture)
      assert.deepEqual(errors,[])
      return
    }
    // Load the wizard permalink before the app resolves the default route.
    const initial=process.argv.includes('--wizard-choices')?'#/chars/new':
      process.argv.includes('--drawer-check')?'#/handbook':''
    await page.goto(url+initial)
    await page.waitForSelector('canvas',{timeout:20000})
    if (process.argv.includes('--chat-history')) {
      assert.ok(process.argv.includes('--signed-in'))
      const {chatHistorySmoke}=await import('./party-smoke.mjs')
      await chatHistorySmoke(page,url,capture,api.requests)
      const historyUrl=url+'api/char/courier/interactions?sessionUuid=mail&peer=peer'
      assert.deepEqual(errors,['503 '+historyUrl+'&before=277','403 '+historyUrl])
      return
    }
    if (process.argv.includes('--chat-pair')) {
      assert.ok(process.argv.includes('--signed-in'))
      const {partyChatPairSmoke}=await import('./party-smoke.mjs')
      await partyChatPairSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--party-notices')) {
      assert.ok(process.argv.includes('--signed-in'))
      const {partyNoticesSmoke}=await import('./party-smoke.mjs')
      await partyNoticesSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--practice-cards')) {
      const {practiceCardsSmoke}=await import('./rules-edition-smoke.mjs')
      const failed=await practiceCardsSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,Array(failed).fill('503 '+url+'api/suggest/24'))
      return
    }
    if (process.argv.includes('--practice')) {
      const {practiceSmoke}=await import('./rules-edition-smoke.mjs')
      await practiceSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--rules-editions')) {
      const {rulesEditionSmoke}=await import('./rules-edition-smoke.mjs')
      await rulesEditionSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--search-controls')) {
      assert.ok(!process.argv.includes('--signed-in'),'Use the guest fixture to exercise remote results')
      const {searchControlsSmoke}=await import('./search-smoke.mjs')
      await searchControlsSmoke(page,url,capture)
      assert.deepEqual(errors,['503 '+url+'api/suggest/search?q='+encodeURIComponent('концентрация')+'&limit=12&sourceId=1'])
      return
    }
    if (process.argv.includes('--prior-preferences')) {
      const {preferencesSmoke}=await import('./prior-preferences-smoke.mjs')
      await preferencesSmoke(page,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--catalogue-picker')) {
      await cataloguePickerSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--handbook-groups')) {
      await handbookGroupsSmoke(page,url,capture,api.requests,process.argv.includes('--signed-in'))
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--handbook-results')) {
      assert(!process.argv.includes('--signed-in'),
        'Run --handbook-results as a guest to exercise server pagination. For signed-in snapshots use --offline-handbook.')
      const {handbookResultsSmoke}=await import('./handbook-results-smoke.mjs')
      await handbookResultsSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--guest-wizard')) {
      assert(!process.argv.includes('--signed-in'))
      await guestWizardSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--startup')) {
      const {startupSmoke}=await import('./startup-smoke.mjs')
      await startupSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--sheet-links')) {
      const {sheetLinksSmoke}=await import('./sheet-links-smoke.mjs')
      await sheetLinksSmoke(page,url,api.requests,output)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--guide')) {
      await guideSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,process.argv.includes('--guide-controls')?['503 '+url+'api/account/tutorials']:[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--account-files')) {
      const {accountFilesSmoke}=await import('./account-files-smoke.mjs')
      await accountFilesSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,['503 '+url+'api/account/storage','403 '+url+'api/account/storage'])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--password-change')) {
      const {passwordChangeSmoke}=await import('./password-change-smoke.mjs')
      await passwordChangeSmoke(page,url,capture,output)
      assert.deepEqual(errors,['400 '+url+'api/account/password'])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--profile-expiry')) {
      const {profileExpirySmoke}=await import('./profile-expiry-smoke.mjs')
      await profileExpirySmoke(page,url,capture)
      assert.deepEqual(errors,['401 '+url+'api/char/hero/data'])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--profile-boundary')) {
      const {profileBoundarySmoke}=await import('./profile-boundary-smoke.mjs')
      await profileBoundarySmoke(page,url,capture,api.requests,output)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--sheet-failure')) {
      const {sheetFailureSmoke}=await import('./sheet-failure-smoke.mjs')
      await sheetFailureSmoke(page,url,api.requests,output)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--sheet-loading')) {
      const {sheetLoadingSmoke}=await import('./sheet-loading-smoke.mjs')
      await sheetLoadingSmoke(page,url,capture)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--offline-handbook')) {
      const {handbookOfflineSmoke}=await import('./handbook-offline-smoke.mjs')
      await handbookOfflineSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    const flow=process.argv.includes('--wizard-flow')
    const choices=process.argv.includes('--wizard-choices')
    if(process.argv.includes('--wizard-conflict'))
      assert(process.argv.includes('--wizard-return') && !process.argv.includes('--dev'))
    if(process.argv.includes('--wizard-return')){
      assert(process.env.DND_TEST_VUE_DIST,'Set DND_TEST_VUE_DIST to the frozen Vue distribution')
      assert((flow && !process.argv.includes('--wizard-kit') && !process.argv.includes('--red-recipes')) ||
        (choices && process.argv.includes('--wizard-grant')),'A complete creation scenario is required')
    }
    if(flow || choices){
      assert(process.argv.includes('--signed-in') && !(flow && choices))
      if(flow){
        const {wizardFlow}=await import('./wizard-flow-smoke.mjs')
        await wizardFlow(page,url,capture,api.requests)
      }else await choiceSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--master-pair')) {
      assert(process.argv.includes('--signed-in'))
      const {masterPair}=await import('./master-pair.mjs')
      await masterPair(page,url,capture,output,api.requests)
      assert.deepEqual(errors,process.argv.includes('--master-conflict')?['409 '+url+'api/char/hero/data']:[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--stock-wide')) {
      const {stockDesktopSmoke}=await import('./stock-smoke.mjs')
      await stockDesktopSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--stock')) {
      const {stockSmoke}=await import('./stock-smoke.mjs')
      await stockSmoke(page,url,capture)
      assert.deepEqual(errors,[])
      return
    }
    if ((process.argv.includes('--dev') || process.argv.includes('--focused')) && process.argv.includes('--signed-in')) {
      if (process.argv.includes('--collections')) {
        await collectionSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--portrait-edit') || process.argv.includes('--appearance-edit')) {
        const {portraitEditSmoke}=await import('./portrait-edit-smoke.mjs')
        try { await portraitEditSmoke(page,url,capture,api.requests,lostPortrait) }
        finally { lostPortrait?.release.resolve() }
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--gallery')) {
        await gallerySmoke(page,url,capture,api.requests,output)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--schedule')) {
        const {scheduleSmoke}=await import('./schedule-smoke.mjs')
        await scheduleSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--journal-quest')) {
        const {questSmoke}=await import('./diary-smoke.mjs')
        await questSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--initiative-red')) {
        const {redInitiativeSmoke}=await import('./initiative-red-smoke.mjs')
        await redInitiativeSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--initiative')) {
        const {initiativeSmoke}=await import('./initiative-smoke.mjs')
        await initiativeSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--encounter-order')) {
        const {encounterOrderSmoke}=await import('./encounter-order-smoke.mjs')
        await encounterOrderSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--initiative-editor')) {
        const {initiativeEditorSmoke}=await import('./initiative-editor-smoke.mjs')
        await initiativeEditorSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--experience')) {
        const {experienceSmoke}=await import('./experience-smoke.mjs')
        await experienceSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--npc-effects')) {
        const {npcEffectsSmoke}=await import('./npc-effects-smoke.mjs')
        await npcEffectsSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--encounter-statuses')) {
        const {encounterStatusesSmoke}=await import('./encounter-statuses-smoke.mjs')
        await encounterStatusesSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--impacts')) {
        const {impactSmoke}=await import('./impacts-smoke.mjs')
        await impactSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--challenge')) {
        const {challengeSmoke}=await import('./challenge-smoke.mjs')
        await challengeSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--roster-art')) {
        await rosterArtSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--reserves')) {
        const {reserveSmoke}=await import('./reserves-smoke.mjs')
        await reserveSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--manual-npc')) {
        const {manualNpcSmoke}=await import('./manual-npc-smoke.mjs')
        await manualNpcSmoke(page,url,capture,process.argv.includes('--npc-red'))
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--participant-defenses')) {
        await participantDefensesSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--encounter-health')) {
        const {encounterHealthSmoke}=await import('./encounter-health-smoke.mjs')
        await encounterHealthSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--party-peers')) {
        const {partyPeers}=await import('./party-peers-smoke.mjs')
        await partyPeers(page,url,capture,output)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--master-sheet')) {
        const {masterSheetSmoke}=await import('./master-sheet-smoke.mjs')
        await masterSheetSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--journal-long')) {
        const {longJournalSmoke}=await import('./diary-smoke.mjs')
        await longJournalSmoke(page,url,capture)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--journal-conflict')) {
        const {journalConflictSmoke}=await import('./diary-smoke.mjs')
        await journalConflictSmoke(page,url,capture)
        assert.deepEqual(errors,['409 '+url+'api/journals/own/entries/28','409 '+url+'api/journals/own/sections/21/entries/order'])
        return
      }
      if (process.argv.includes('--sheet-records')) {
        const {sheetRecordsSmoke}=await import('./diary-smoke.mjs')
        await sheetRecordsSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--spell-creation')) {
        const {spellCreationSmoke}=await import('./spell-smoke.mjs')
        await spellCreationSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--group-cast')) {
        const {groupCastSmoke}=await import('./spell-smoke.mjs')
        await groupCastSmoke(page,url,capture,api.requests,api.resolveCast)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--dawn')) {
        const {dawnSmoke}=await import('./abilities-smoke.mjs')
        await dawnSmoke(page,url,capture,api.requests,historyEvents)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--transfer-decision')) {
        const {transferDecisionSmoke}=await import('./sheet-transfer-smoke.mjs')
        await transferDecisionSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--sheet-transfer')) {
        const {sheetTransferSmoke}=await import('./sheet-transfer-smoke.mjs')
        await sheetTransferSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--round-pair')) {
        const {roundPair}=await import('./exchange-pair.mjs')
        await roundPair(page,url,capture,api.requests,output)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--exchange-pair')) {
        const {exchangePair}=await import('./exchange-pair.mjs')
        await exchangePair(page,url,capture,api.requests,output)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--coins')) {
        const {coinsSmoke}=await import('./party-smoke.mjs')
        await coinsSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--inventory-events')) {
        const {inventoryEventsSmoke}=await import('./inventory-events-smoke.mjs')
        await inventoryEventsSmoke(page,url,capture,api.requests,historyEvents)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--dev') && process.argv.includes('--red-play')) {
        await redSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--red-records')) {
        const {redRecordsSmoke}=await import('./red-records-smoke.mjs')
        await redRecordsSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--resource-revoked')) {
        const {revokedResourceSmoke}=await import('./resource-revoked-smoke.mjs')
        await revokedResourceSmoke(page,url,capture)
        assert.deepEqual(errors,['403 '+url+'api/char/hero/data'])
        return
      }
      if (process.argv.includes('--resources')) {
        await resourcesSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--mixed-rows')) {
        const {mixedRowsSmoke}=await import('./resources-smoke.mjs')
        await mixedRowsSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--resource-events')) {
        const {resourceSmoke}=await import('./abilities-smoke.mjs')
        await resourceSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--hp-events')) {
        const {healthEvents}=await import('./dnd-controls-smoke.mjs')
        await healthEvents(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--level-up')) {
        const {levelSmoke}=await import('./level-up-smoke.mjs')
        await levelSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--edit-conflict')) {
        await catalogueRecordSmoke(page,url,capture,api.requests)
        assert.equal(errors.length,1)
        assert.ok(errors[0].startsWith('409 '+url+'api/items/117?expectedVersion='))
        return
      }
      if (process.argv.includes('--auto-preview')) {
        const {autoPreviewSmoke}=await import('./preview-smoke.mjs')
        await autoPreviewSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--library')) {
        const {librarySmoke}=await import('./library-smoke.mjs')
        await librarySmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--palette')) {
        const {paletteSmoke}=await import('./palette-smoke.mjs')
        await paletteSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--table')) {
        const {tableSmoke}=await import('./table-smoke.mjs')
        await tableSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--inventory-grid')) {
        const {inventoryGridSmoke}=await import('./inventory-grid-smoke.mjs')
        await inventoryGridSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--combat-routes')) {
        const {combatRoutesSmoke}=await import('./combat-routes-smoke.mjs')
        await combatRoutesSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--world-peer')) {
        const {worldPeerSmoke}=await import('./world-peer-smoke.mjs')
        await worldPeerSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--world-navigation')) {
        await worldNavigationSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--world-links')) {
        const {worldLinksSmoke}=await import('./world-links-smoke.mjs')
        await worldLinksSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,['403 '+url+'api/sessions/table/locations/41?expectedVersion=fixture-v1'])
        return
      }
      if (process.argv.includes('--world-conflict')) {
        await worldSmoke(page,url,capture,api.requests)
        assert.equal(errors.length,1)
        assert.ok(errors[0].startsWith('409 '+url+'api/sessions/table/locations/41?expectedVersion='))
        return
      }
      if (process.argv.includes('--invitation')) {
        const {invitationSmoke}=await import('./invitation-smoke.mjs')
        await invitationSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--world-image')) {
        const {worldImage}=await import('./world-image.mjs')
        await worldImage(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--display-queue')) {
        const {displayQueueSmoke}=await import('./display-queue-smoke.mjs')
        await displayQueueSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--report-review')) {
        const {reportReviewSmoke}=await import('./report-review-smoke.mjs')
        await reportReviewSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,['503 '+url+'api/error-reports'])
        return
      }
      if (process.argv.includes('--admin-access')) {
        const {adminAccessSmoke}=await import('./admin-access-smoke.mjs')
        await adminAccessSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,['401 '+url+'api/admin-panel/users/8/roles',
          '403 '+url+'api/error-report-review/reports'])
        return
      }
      if (process.argv.includes('--music-recovery')) {
        await musicSmoke(page,url,capture,api.requests,true)
        assert.deepEqual(errors,['503 '+url+'api/sessions/table/music',
          '503 '+url+'api/public/sessions/DEMO/presentation/music'])
        return
      }
      if (process.argv.includes('--map-collision')) {
        const {mapCollisionSmoke}=await import('./map-collision-smoke.mjs')
        await mapCollisionSmoke(page,url,capture)
        assert.deepEqual(errors,['409 '+url+'api/sessions/table/maps/copy'])
        return
      }
      if (process.argv.includes('--story-graph')) {
        const {storyGraphSmoke}=await import('./story-graph-smoke.mjs')
        await storyGraphSmoke(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      const auditProbes = [['--red-checks',redCheckSmoke],['--red-roles',redRoleSmoke],['--red-implants',redImplantsSmoke],['--red-weapon',redWeaponSmoke],['--red-damage',redDamageSmoke],['--vampire',vampireSmoke],['--snapshot',snapshotSmoke],['--timer-windows',timerWindowsSmoke],['--prior-session',priorSessionSmoke],['--prior-wizard',priorWizardSmoke],['--recovery-lock',recoveryLockSmoke],['--admin',adminSmoke],['--atlas',atlasSmoke],['--texture',textureSmoke],['--normal',normalSmoke],['--editor',editorSmoke],['--cameras',cameraSmoke],['--image-map',imageMapSmoke],['--scene',sceneSmoke],['--glass',glassSmoke],['--ground',groundSmoke],['--materials',materialsSmoke],['--story-motion',storyMotionSmoke],['--story-blocks',storyBlocksSmoke],['--display',displaySmoke], ['--sequence',sequenceSmoke], ['--session',sessionSmoke], ['--diary',diarySmoke], ['--effects',effectsSmoke], ['--party',partySmoke], ['--equipment',equipmentSmoke], ['--potions',potionsSmoke], ['--abilities',abilitiesSmoke], ['--stats',statSmoke], ['--dnd-controls',dndControlsSmoke], ['--systems',systemSmoke], ['--red-surface',redSurfaceSmoke], ['--world',worldSmoke],['--world-scene',worldSceneSmoke], ['--queue',queueSmoke], ['--recovery',recoverySmoke], ['--reconnect',reconnectSmoke]]
        .filter(([flag])=>process.argv.includes(flag) || (flag==='--prior-wizard' && process.argv.includes('--wizard-media')))
      if (auditProbes.length) {
        assert.equal(auditProbes.length,1,'Run each sync scenario with a fresh fixture')
        await auditProbes[0][1](page,url,capture,api.requests)
        const rejected=process.argv.includes('--wizard-media') && process.argv.includes('--wizard-rejected-icon')
        const denied=rejected?api.requests.filter(row=>row.startsWith('PUT /chars/creation/')).slice(0,2):[]
        const missing=process.argv.includes('--prior-session') && process.argv.includes('--prior-deleted')
        assert.deepEqual(errors,missing?['404 '+url+'api/sessions/table/scenes/11/block-graph']:
          denied.map(row=>'400 '+url+'api'+row.slice(4)))
        return
      }
      const handbookProbes = [
        ['--search',searchSmoke], ['--catalogue-record',catalogueRecordSmoke],
        ['--catalogue',catalogueSmoke], ['--dictionary',dictionarySmoke], ['--dictionary-svg',dictionarySvgSmoke], ['--creation-retry',creationRetrySmoke],
        ['--structure',structureSmoke], ['--formula',formulaSmoke],
        ['--catalogue-images',catalogueImagesSmoke], ['--catalogue-rows',catalogueRowsSmoke], ['--action-links',actionLinksSmoke],
        ['--progression',progressionSmoke], ['--combat-editor',combatEditorSmoke], ['--choice-editor',choiceEditorSmoke], ['--stock-editor',stockEditorSmoke],
        ['--special-weapon',specialWeaponSmoke],
      ].filter(([flag])=>process.argv.includes(flag))
      if (handbookProbes.length) {
        assert.equal(handbookProbes.length,1,'Run each handbook scenario with a fresh fixture')
        await handbookProbes[0][1](page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
      if (process.argv.includes('--creation')) {
        await creationSmoke(page, url, api.requests)
        assert.deepEqual(errors, [])
        return
      }
      const probe = process.argv.includes('--rich-sheet') ? (await import('./rich-sheet-smoke.mjs')).richSheetSmoke
        : process.argv.includes('--rolls') ? rollSmoke
        : process.argv.includes('--reroll') ? rerollSmoke
        : process.argv.includes('--spells') ? spellSmoke : null
      if (probe) {
        await probe(page,url,capture,api.requests)
        assert.deepEqual(errors,[])
        return
      }
    }
    if (process.argv.includes('--signed-in') && (process.argv.includes('--note-red') || process.argv.includes('--note-v20'))) {
      await noteRollEditorSmoke(page,url,capture,api.requests,process.argv.includes('--note-red'))
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--rich-roll')) {
      const {richRollSmoke}=await import('./rich-roll-smoke.mjs')
      await richRollSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--personal-notes')) {
      const {personalNotes}=await import('./personal-notes-smoke.mjs')
      await personalNotes(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--print-layout')) {
      await printLayout(page,url,output)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--heavy-sheet')) {
      const {heavySheetSmoke}=await import('./weapon-smoke.mjs')
      await heavySheetSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--weapons')) {
      const {weaponSmoke}=await import('./weapon-smoke.mjs')
      await weaponSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--slot-refresh')) {
      const {slotRefreshSmoke}=await import('./spell-smoke.mjs')
      await slotRefreshSmoke(page,url,capture,api.requests,slotActor)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--spell-charge')) {
      const {spellChargeSmoke}=await import('./spell-smoke.mjs')
      await spellChargeSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--grant-visibility')) {
      const {grantVisibilitySmoke}=await import('./spell-smoke.mjs')
      await grantVisibilitySmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--equipment-source')) {
      const {equipmentSourceSmoke}=await import('./metrics-smoke.mjs')
      await equipmentSourceSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--metrics')) {
      const {metricsSmoke}=await import('./metrics-smoke.mjs')
      await metricsSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--sheet-motion')) {
      const {sheetMotionSmoke}=await import('./sheet-motion-smoke.mjs')
      await sheetMotionSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--menus')) {
      const {menuSmoke}=await import('./menu-smoke.mjs')
      await menuSmoke(page,url,capture,process.argv.includes('--signed-in'))
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--map-preview')) {
      await previewSmoke(page,url,capture)
      assert.deepEqual(errors,[])
      return
    }
    if (historyStream) {
      assert.ok(process.argv.includes('--signed-in'))
      const {longChronicleSmoke}=await import('./chronicle-smoke.mjs')
      await longChronicleSmoke(page,url,capture,api.requests,historyStream)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--chronicle-filters')) {
      assert.ok(process.argv.includes('--signed-in'))
      await chronicleFiltersSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (redAcid) {
      await page.setViewportSize({width:390,height:915})
      await page.goto('about:blank')
      const live=page.waitForResponse(r=>r.url().startsWith(url+'api/sessions/table/live')&&r.ok(),{timeout:15000})
      await page.goto(url+'#/sessions/table?view=events')
      await live
      await page.waitForSelector('canvas')
      await capture('red-acid-history',2300)
      assert.ok(page.url().includes('sessions/table?view=events'))
      assert.deepEqual(errors,[])
      return
    }
    if (chronicle) {
      await chronicleSmoke(page,url,capture)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--tablet')) {
      await tabletSmoke(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      console.log('Tablet RED resize, single-field save and V20 health change passed')
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--map-review')) {
      await mapPeers(page,url,capture,api.requests,true)
      assert.deepEqual(errors,['409 '+url+'api/maps/library'])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--offline-map') &&
        (process.argv.includes('--dev') || process.argv.includes('--focused'))) {
      await offlineMap(page,url,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--map-peers')) {
      await mapPeers(page,url,capture,api.requests)
      assert.deepEqual(errors,[])
      console.log('Map editors: revoked autosave, stale save, explicit retry and reload passed')
      return
    }
    if (process.argv.includes('--signed-in') && process.argv.includes('--profile')) {
      await sceneProfile(page,url,output,api.requests)
      assert.deepEqual(errors,[])
      return
    }
    assert.ok(!process.argv.includes('--focused'),'No focused scenario matched these flags')
    await capture('home',2200)
    for (const [name,route] of [['index','handbook'],['list','handbook/objects/8'],['item','handbook/item/50'],
      ['rules','rules/dnd5e/2014/basics'],['wizard','chars/new']]) {
      await page.goto(url+'#/'+route)
      await capture(name,1200)
    }
    if (process.argv.includes('--reading')) {
      for (const slug of ['basics','character-sheet','checks','combat-turn','attacks','health','spellcasting','conditions']) {
        await page.goto(url + '#/rules/' + slug)
        await capture('rule-' + slug)
      }
      await page.goto(url + '#/handbook?type=9&item=51')
      await capture('entry-links', 1300)
      assert.ok(api.requests.includes('GET /suggest/batch'))
      await page.mouse.click(352,519)
      await capture('entry-expanded')
      const previous = api.requests.filter(s=>s==='GET /items/by-ids').length
      await page.mouse.click(260,620)
      await page.waitForTimeout(800)
      assert.ok(api.requests.filter(s=>s==='GET /items/by-ids').length > previous)
      assert.equal(new URL(page.url()).hash, '#/handbook/item/54?sourceVersionId=1')
    }
    assert.ok(api.requests.includes('GET /sources'))
    if(process.argv.includes('--signed-in'))assert.ok(api.requests.includes('GET /handbook/sync'))
    else assert.ok(api.requests.includes('GET /items/by-ids'))
    if(process.argv.includes('--signed-in')){
      for (const [name,route] of [['characters','chars'],['sheet','char/hero'],['sessions','sessions'],
        ['table','sessions/table'],['maps','maps'],['plan','maps/editor/library'],['admin','admin'],['account','account']]) {
        await page.goto(url+'#/'+route)
        await capture(name)
      }
      await page.mouse.click(75, 193)
      await capture('account-guides')
      await page.mouse.click(333, 193)
      await capture('account-storage')
      assert.ok(api.requests.includes('GET /account/tutorials'))
      assert.ok(api.requests.includes('GET /account/storage'))
      assert.ok(!api.requests.includes('POST /account/tutorials/reset'))
      for(const size of [{width:834,height:1100},{width:1440,height:980}]) {
        await page.setViewportSize(size)
        await page.goto(url+'#/handbook')
        await capture('index-'+size.width)
        await page.goto(url+'#/char/hero')
        await capture('sheet-'+size.width)
      }
      for (const p of ['/chars','/char/hero','/sessions/table','/sessions/table/live','/maps/library','/maps/models','/admin-panel/stats'])
        assert.ok(api.requests.includes('GET '+p),p)
    } else {
      await page.goto(url+'#/sessions')
      await capture('login')
      assert.ok(!api.requests.includes('GET /sessions'))
    }
    await page.evaluate(async () => {
      await Promise.race([
        navigator.serviceWorker.ready,
        new Promise((_,reject)=>setTimeout(()=>reject(new Error('Service worker timeout')),15000))
      ])
    })
    await page.waitForFunction(()=>navigator.serviceWorker.controller!==null)
    await page.evaluate(async () => {
      const match = await caches.match(new URL('index.html',location.href))
      if (!match) throw new Error('Missing shell')
    })
    if (process.argv.includes('--signed-in') && process.argv.includes('--rolls'))
      await rollSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--equipment'))
      await equipmentSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--effects'))
      await effectsSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--reroll'))
      await rerollSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--collections'))
      await collectionSmoke(page, url, capture, api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--stats'))
      await statSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--spells'))
      await spellSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--admin'))
      await adminSmoke(page, url, capture, api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--music'))
      await musicSmoke(page, url, capture, api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--atlas'))
      await atlasSmoke(page, url, capture, api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--editor'))
      await editorSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--scene'))
      await sceneSmoke(page, url, capture, api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--decals'))
      await decalsSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--image-map'))
      await imageMapSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--cameras'))
      await cameraSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--textures'))
      await textureSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--normals'))
      await normalSmoke(page,url,capture)
    if (process.argv.includes('--signed-in') && process.argv.includes('--glass'))
      await glassSmoke(page,url,capture)
    if (process.argv.includes('--signed-in') && process.argv.includes('--ground'))
      await groundSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--diary'))
      await diarySmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--session'))
      await sessionSmoke(page, url, capture, api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--story-blocks'))
      await storyBlocksSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--reconnect'))
      await reconnectSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--display'))
      await displaySmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--red-surface'))
      await redSurfaceSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--systems'))
      await systemSmoke(page, url, capture)
    if (process.argv.includes('--signed-in') && process.argv.includes('--red-play'))
      await redSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--rooms'))
      await roomsSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--dnd-controls'))
      await dndControlsSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--abilities'))
      await abilitiesSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--feats'))
      await featsSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--resources'))
      await resourcesSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--queue'))
      await queueSmoke(page,url,capture)
    if (process.argv.includes('--signed-in') && process.argv.includes('--party'))
      await partySmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--search'))
      await searchSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--sheet-actions'))
      await sheetSmoke(page, url)
    if (process.argv.includes('--signed-in') && process.argv.includes('--creation'))
      await creationSmoke(page, url, api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--offline-map'))
      await offlineMap(page, url, api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--catalogue'))
      await catalogueSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--gallery'))
      await gallerySmoke(page,url,capture,api.requests,output)
    if (process.argv.includes('--signed-in') && process.argv.includes('--structure'))
      await structureSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--guides'))
      await guideSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--world'))
      await worldSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--vampire'))
      await vampireSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--sequence'))
      await sequenceSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--materials'))
      await materialsSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--potions'))
      await potionsSmoke(page,url,capture,api.requests)
    if (process.argv.includes('--signed-in') && process.argv.includes('--recovery'))
      await recoverySmoke(page,url,capture,api.requests)
    const privateCache = await page.evaluate(async () => {
      const urls = await Promise.all((await caches.keys()).map(async key => (await (await caches.open(key)).keys()).map(q => q.url)))
      return urls.flat().some(url=>url.includes('/api/'))
    })
    assert.equal(privateCache,false)
    // The full-width game loop draws its own arrows. A cold offline reload
    // must not depend on a previously cached symbol font.
    if (process.argv.includes('--offline-desktop')) await page.setViewportSize({width:1440,height:980})
    await page.goto(url+'#/rules/dnd5e/2014/basics')
    await page.waitForTimeout(500)
    // Track only the cold offline document. Cancelling an in-flight image on the
    // old page is indistinguishable from a missing file in a shared request log.
    const offline=await context.newPage()
    await offline.setViewportSize(page.viewportSize())
    const missing=[]
    offline.on('requestfailed',req=>{
      const address=new URL(req.url())
      if(!address.pathname.startsWith('/api/'))missing.push([address.pathname,req.failure()?.errorText])
    })
    offline.on('pageerror',err=>errors.push(err.message))
    offline.on('response',r=>{if(r.status()>=400 && !r.url().endsWith('favicon.ico'))errors.push(r.status()+' '+r.url())})
    await page.goto('about:blank')
    await context.setOffline(true)
    const asset=offline.waitForResponse(r=>r.url().endsWith('/files/rules-2014.json') && r.fromServiceWorker(),{timeout:15000})
    const shell=await offline.goto(url+'#/rules/dnd5e/2014/basics')
    assert.ok(shell?.fromServiceWorker())
    await offline.waitForSelector('canvas',{timeout:15000})
    await asset
    await offline.waitForTimeout(2000)
    await offline.screenshot({path:path.join(output,'offline-rules.png')})
    await sheetEngineSmoke(offline)
    for(const file of ['game_loop_1_situation.webp','lucide_sparkles.xml']){
      const address=url+'composeResources/ru.dndshare.resources/drawable/'+file
      const [response,bytes]=await Promise.all([
        offline.waitForResponse(r=>r.url()===address && r.fromServiceWorker(),{timeout:5000}),
        offline.evaluate(async address=>(await (await fetch(address)).arrayBuffer()).byteLength,address),
      ])
      assert.ok(response.ok() && bytes>0,file)
    }
    console.log('Offline requests failed',missing.slice(0,12))
    assert.deepEqual(missing,[])
    await page.context().setOffline(false)
    assert.deepEqual(errors,[])
    console.log('Passed',api.requests.length,'API requests, screenshots in',output)
  } finally {await browser.close()}
}
