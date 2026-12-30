// Explicit, read-only snapshot. Ordinary Gradle builds never contact the game API.
import {wizardOpening} from './wizard-open.mjs'
import {advancementVectors} from './advancement.mjs'
import {createRequire} from 'node:module'
import {fileURLToPath,pathToFileURL} from 'node:url'
import fs from 'node:fs/promises'
import path from 'node:path'
import assert from 'node:assert/strict'

const root=fileURLToPath(new URL('../../frontend/',import.meta.url))
const output=fileURLToPath(new URL('../build/creation-parity/',import.meta.url))
const {createServer}=await import(pathToFileURL(createRequire(path.join(root,'package.json')).resolve('vite')))
const itemTypes=[1,2,3,4,5,7,8,9,10,11,12,13,14,16,17,18,19]
async function get(route) {
  const reply=await fetch('https://dndshare.ru/api/'+route,{signal:AbortSignal.timeout(30000),redirect:'error'})
  if(!reply.ok) throw Error(route+' HTTP '+reply.status)
  return reply.json()
}
async function snapshot() {
  const game=(await get('sources')).sources.find(source=>source.name==='DND5e')
  const editions=[]
  for(const version of ['2014','2024']) {
    const id=game.versions.find(row=>String(row.version)===version).id
    const items=[]
    for(const type of itemTypes) {
      const seen=new Set()
      for(let offset=0;;) {
        const {items:page}=await get('items?sourceId='+game.id+'&sourceVersionId='+id+'&typeId='+type+'&limit=500&offset='+offset)
        if(!page.length)break
        for(const row of page){
          assert(!seen.has(row.id),'Repeated item from pagination '+row.id)
          seen.add(row.id)
          if(!row.userId && !row.hidden)items.push(row)
        }
        offset+=page.length
      }
    }
    editions.push({version,id,items})
  }
  const suggests={}
  for(const type of [3,4,5,6,7,12,15,16])suggests[type]=(await get('suggest/'+type)).items.filter(row=>!row.userId)
  const red=(await get('cyberpunk-red/catalogue')).items.filter(row=>!row.userId&&!row.hidden)
  return {editions,suggests,red,loadedAt:new Date().toISOString()}
}
const select=item=>item?{id:item.id,name:item.name,item}:null
function children(parent,options,key) {
  const rows=options.filter(row=>Number(row.data[key]?.id??row.data[key])===parent.id)
  return rows.length?rows:[null]
}
function vectors({version,items},build,grantedSpellsAt,suggests,{abilitySpellGrantRows,syncAbilityGrantedSpells},opened,gear,bgRules) {
  const byId=new Map(items.map(item=>[item.id,item]))
  let refreshed=0
  const labels=new Map(Object.entries(suggests).map(([type,list])=>[String(type),new Map(list.map(row=>[Number(row.id),row.value]))]))
  const suggestValue=(type,id)=>labels.get(String(type))?.get(Number(id))||''
  const stats=['STR','DEX','CON','INT','WIS','CHA']
  const persona={alignment:'Законно-добрый',appearance:'<p>Шрам</p>',traits:'<p>Верность</p>',age:'35'}
  const byType=type=>items.filter(item=>item.typeId===type)
  const races=byType(8),classes=byType(9),subs=byType(16),specialties=byType(17),bg=byType(11)
  assert(races.length && classes.length && bg.length,'Incomplete edition '+version)
  const raceAbilityItems=byType(3),classAbilityItems=byType(4)
  const pool=items.filter(row=>[1,2,12,13,14,19].includes(row.typeId))
  const outfits=new Map(classes.map(cls=>{
    const profile=gear.resolveStartingEquipmentProfile(gear.startingEquipmentProfile(cls,version),pool)
    const kit=firstKit(profile)
    return [cls.id,{kit,equipment:gear.selectedStartingEquipment(profile,kit)}]
  }))
  const cases=[]
  for(const race of races) for(const sub of children(race,subs,'race')) {
    for(const variant of (race.data.variants?.length?race.data.variants:[null])) {
      for(const cls of classes) for(const spec of (cls.data.subclass_level===1?children(cls,specialties,'class'):[null])) {
        const chosen={race:select(race),charClass:select(cls),subrace:select(sub),subclass:select(spec),background:select(bg[cases.length%bg.length])}
        const raceVariant=variant?.value??''
        const grantedSpellIds=[...new Set(grantedSpellsAt([cls,spec].filter(Boolean),1).map(row=>row.spellId))]
        const {kit,equipment}=outfits.get(cls.id)
        const built=build({...chosen,rulesVersion:version,raceVariant,suggestValue,persona,
          equipment,backgroundEquipment:bgRules.backgroundStartingEquipment(chosen.background.item,items,{}),
          originFeat:items.find(item=>item.id===chosen.background.item.data.origin_feat_id),
          raceAbilityItems,classAbilityItems,grantedSpellIds,scores:{STR:15,DEX:14,CON:13,INT:12,WIS:10,CHA:8}})
        // Capture the exact persisted shape before the editor recomputes grants.
        const vueDocument=structuredClone(built.data)
        const result=built.data.values
        const scores=['STR','DEX','CON','INT','WIS','CHA'].map(stat=>result[stat].value.base+result[stat].value.bonuses.reduce((n,x)=>n+x.value,0))
        const selected=Object.fromEntries(Object.entries(chosen).filter(([,v])=>v).map(([k,v])=>[k,v.id]))
        const ids=list=>(list||[]).map(row=>Number(row.id)).sort((a,b)=>a-b)
        const book=result.spells
        // The Vue editor refreshes grants after buildCharacterData has populated values.classes.
        const sources=[...ids(result.abilities_class),...ids(result.abilities_race),...ids(result.abilities_feats)]
          .map(id=>byId.get(id)).filter(Boolean)
        const grants=syncAbilityGrantedSpells(book?.grants,abilitySpellGrantRows(sources,result))
        const beforeOpen=ids(book?.grants)
        if (JSON.stringify(beforeOpen)!==JSON.stringify(ids(grants))) refreshed++
        const proficiencies=Object.fromEntries(Object.entries(result.proficiencies||{})
          .filter(([,v])=>v.length).map(([key,v])=>[key,[...new Set(v)].sort()]))
        const skills=Object.fromEntries(stats.flatMap(stat=>Object.entries(result[stat].skills||{})
          .filter(([,row])=>row.up).map(([key,row])=>[key,Number(row.up)])))
        cases.push({selected,raceVariant,kit,vueDocument,opened:opened(result),hp:result.hp.current,speed:result.speed.base,scores,defenses:result.defenses||[],
          raceFeatures:ids(result.abilities_race),classFeatures:ids(result.abilities_class),
          feats:ids(result.abilities_feats),saves:stats.filter(stat=>result[stat].save_up),proficiencies,skills,notes:result.notes||'',
          identity:Object.fromEntries(Object.keys(persona).map(k=>[k,result['person_'+k]])),
          beforeOpen,spells:ids(grants),slots:book?.slot_pools||{long_rest:[],short_rest:[]},
          tabs:(book?.tabs||[]).map(tab=>[tab.class_item_id,tab.mode,String(tab.casting_ability)])})
      }
    }
  }
  console.log(version,cases.length,'base vectors,',Math.max(races.length,classes.length,bg.length),'full drafts,',refreshed,'changed by Vue on opening')
  return cases
}
// V20 creates a name-only document. The second fixture models later edits
// using the actual Vue field definitions, including gaps in named ranks.
async function vampireVectors(server) {
  const {resolveSetting}=await server.ssrLoadModule('/src/features/character-editor/settings/index.js')
  const setting=resolveSetting('VTM20')
  const blocks=setting.sheet.blocks
  const fresh=setting.createData('Агата')
  assert.deepEqual(fresh,{values:{char_name:'Агата'}})
  const populated=structuredClone(fresh)
  const values=populated.values
  const pointLimits={}
  for(const block of Object.values(blocks)){
    const {id,type,content}=block
    if(type==='LINE_POINTS'){
      pointLimits[id]=content.max
      values[id]=content.max
    }else if(type==='LINE_POINTS_LIST'){
      values[id]=Array.from({length:content.rows},(_,i)=>({
        name:i===0?'Влияние':i===2?'Тень':'',value:i===0?3:i===2?content.max:0,
      }))
    }
  }
  assert.ok(Object.keys(pointLimits).length>0)
  Object.assign(values,{clan:'Тореадор',persona:'Наблюдатель',mask:'Хранитель',sire:'Роза',
    nature:'Творец',clan_weakness:'<p>Искусство</p>',notes:'<p>Запись хроники</p>',
    blood_pool:{current:12,max:blocks.blood_pool.content.default},
    health:['bashing','lethal','aggravated','','','',''],
    xp_total:{base:80,bonuses:[{name:'Сцена',value:4}]},xp_spent:15,
    money:{order:blocks.money.preset.map(row=>row.id),amounts:{1:216}}})
  return {pointLimits,cases:[{vueDocument:fresh},{vueDocument:populated}]}
}

async function redVectors(server, rows) {
  const load=name=>server.ssrLoadModule('/src/features/character-editor/settings/cyberpunk-red/'+name+'.js')
  const {RED_ROLES,RED_STATS,RED_SKILLS}=await load('catalogue')
  const {RED_METHODS,RED_CORE_PROFILE:profile,redInitialSkills,redStatsFromRolls,redSkillSpecialization}=await load('creation')
  const {finishRedCreation,redCatalogueItem}=await load('equipment')
  const {RED_STARTING_KITS}=await load('startingKits')
  const items=rows.map(redCatalogueItem)
  const costs=new Map(RED_SKILLS.map(skill=>[skill.key,skill.costMultiplier||1]))
  const vectors=[]
  for(const {key:role} of RED_ROLES)for(const method of RED_METHODS){
    const choices={nativeLanguage:'Русский',homeArea:'Твой дом',
      specializations:Object.fromEntries(RED_SKILLS.map(skill=>[skill.key,'Example']))}
    const rolls=method==='complete'?[]:Array.from({length:method==='streetrat'?1:RED_STATS.length},(_,i)=>i+1)
    const stats=method==='complete'?Object.fromEntries(RED_STATS.map(({key})=>[key,key==='REF'?8:6])):
      redStatsFromRolls(role,method,rolls)
    const skills=redInitialSkills(role,method,choices)
    const paid=skills.filter(skill=>skill.specialization!==choices.nativeLanguage)
    if(method==='complete')for(const {key} of RED_SKILLS){
      if(!paid.some(skill=>skill.key===key))paid.push({uid:crypto.randomUUID(),key,rank:0,specialization:redSkillSpecialization(key,choices)})
    }
    if(method!=='streetrat'){
      let remaining=profile.skillBudget-paid.reduce((sum,s)=>sum+s.rank*costs.get(s.key),0)
      for(const row of paid.slice().sort((a,b)=>costs.get(a.key)-costs.get(b.key))){
        const delta=Math.min(profile.skillMax-row.rank,Math.floor(remaining/costs.get(row.key)))
        row.rank+=delta
        remaining-=delta*costs.get(row.key)
        if(delta && !skills.includes(row))skills.push(row)
      }
      assert.equal(remaining,0)
    }
    const kitChoices=Object.fromEntries(RED_STARTING_KITS[role].filter(row=>row.choice).map(row=>[row.choice,0]))
    const draft={name:'Test',role,method,stats,skills,statRolls:rolls,kitChoices,cart:[],...choices}
    const vueDocument=finishRedCreation(draft,items)
    const v=vueDocument.values
    const installed=new Map(v.cyberware.installations.map(row=>[row.uid,row.key]))
    vectors.push({role,method,vueDocument,rolls,ranks:Object.fromEntries(paid.map(s=>[s.key,s.rank])),specializations:choices.specializations,
      expected:{stats:v.stats,hp:v.health.current,humanity:v.humanity.current,luck:v.luck.current,
        cash:v.economy.cashEb,choices:v.roles[0].choices,
        skills:v.skills.map(s=>[s.key,s.rank,s.specialization||''].join('|')).sort(),
        inventory:v.inventory.entries.map(e=>[e.key,e.count,!!e.equipped].join('|')).sort(),
        implants:v.cyberware.installations.map(e=>[e.key,e.location||'',installed.get(e.parentUid)||''].join('|')).sort(),
        programs:v.netrunning.loadedPrograms.map(p=>p.key).sort()}})
  }
  console.log(vectors.length,'RED documents')
  return vectors
}

function firstKit(profile) {
  const picks=rows=>Object.fromEntries((rows??[]).map(p=>[p.id,Array(p.count??1).fill(p.options[0]?.id)]))
  const kit={__fixed:{picks:picks(profile.fixedPicks)}}
  for(const group of profile.groups) {
    const o=group.options[0]
    kit[group.id]={optionId:o.id,picks:picks(o.picks)}
  }
  return kit
}

function possessionCases({items,version},pool,gear,bg,build,suggests) {
  const suggestValue=(type,id)=>suggests[type]?.find(row=>row.id===Number(id))?.value??''
  const cases=[]
  const classes=items.filter(i=>i.typeId===9)
  const backgrounds=items.filter(i=>i.typeId===11)
  const race=select(items.find(i=>i.typeId===8))
  const compact=row=>[row.item_id,row.count??1,row.params??{}]
  for(const [index,origin] of backgrounds.entries()) {
    const cls=classes[index%classes.length]
    const profile=gear.resolveStartingEquipmentProfile(gear.startingEquipmentProfile(cls,version),pool)
    const kit=firstKit(profile)
    const choices=bg.backgroundChoiceProfile(origin,items)
    const base=Object.fromEntries((choices?.choices??[]).map(c=>[c.key,c.options[0]?.id]))
    const variants=[base]
    for(const choice of choices?.choices??[]) {
      for(const row of choice.options.slice(1))variants.push({...base,[choice.key]:row.id})
    }
    if(version==='2024')variants.push(null)
    for(const variant of variants) {
      const grants=variant===null?{items:[],coins:{3:Number(origin.data.starting_gold)||50}}
        :bg.backgroundStartingEquipment(origin,items,variant)
      const tools=bg.backgroundToolItems(origin,items,variant??base)
      const values=build({race,charClass:select(cls),background:select(origin),rulesVersion:version,suggestValue,
        equipment:gear.selectedStartingEquipment(profile,kit),backgroundEquipment:grants,
        startingWallet:{3:gear.selectedStartingGold(profile,kit)},
        backgroundToolProficiencies:bg.backgroundToolProficiencySelections(choices,variant??base),
        scores:{STR:15,DEX:14,CON:13,INT:12,WIS:10,CHA:8}}).data.values
      cases.push({cls:cls.id,origin:origin.id,kit,selected:variant??base,takeGold:variant===null,
        expected:{tools:tools.map(compact),gear:grants.items.map(compact),
          proficient:[...(values.proficiencies?.['Инструменты']??[])].sort(),
          weapons:(values.weapon??[]).map(compact),worn:(values.items?.equipped??[]).map(compact),
          bag:(values.items?.sections??[]).flatMap(s=>s.items.map(compact)),
          coins:[1,2,3,4,5].map(id=>Number(values.money?.amounts?.[id])||0)}})
    }
  }
  return cases
}

await fs.mkdir(output,{recursive:true})
const source=path.join(output,'snapshot.json')
if(process.argv.includes('--refresh')) {
  const data=await snapshot()
  await fs.writeFile(source+'.tmp',JSON.stringify(data))
  await fs.rename(source+'.tmp',source)
}
const sample=JSON.parse(await fs.readFile(source,'utf8'))
const server=await createServer({root,configFile:false,logLevel:'error',resolve:{alias:{'@':path.join(root,'src')}},server:{middlewareMode:true,watch:null}})
try {
  const {buildCharacterData}=await server.ssrLoadModule('/src/features/character-editor/settings/dnd/creation/buildCharacter.js')
  const {grantedSpellsAt}=await server.ssrLoadModule('/src/features/character-editor/blocks/dnd/lib/levelUp.js')
  const spellRules=await server.ssrLoadModule('/src/features/character-editor/blocks/dnd/lib/abilitySpellGrants.js')
  const choices=await server.ssrLoadModule('/src/features/items/lib/itemChoices.js')
  const {featCases}=await import('./feat-cases.mjs')
  const backgroundRules=await server.ssrLoadModule('/src/features/character-editor/settings/dnd/creation/backgroundEquipment.js')
  const equipment=await server.ssrLoadModule('/src/features/character-editor/settings/dnd/creation/startingEquipment.js')
  for(const edition of sample.editions) {
    const pool=edition.items.filter(row=>[1,2,12,13,14,19].includes(row.typeId))
    const parts=(items=[],picks=[],gold=0)=>({
      items:items.map(entry=>[entry.item?.id??null,entry.count??1]),
      picks:picks.map(pick=>[pick.id,pick.count??1,pick.options.map(row=>row.id)]),
      gold,
    })
    edition.kits=edition.items.filter(row=>row.typeId===9).map(row=>{
      const profile=equipment.resolveStartingEquipmentProfile(equipment.startingEquipmentProfile(row,edition.version),pool)
      assert(profile,edition.version+' '+row.name)
      return {id:row.id,fixed:parts(profile.fixed,profile.fixedPicks,profile.gold),
        groups:profile.groups.map(group=>[group.id,group.options.map(o=>[o.id,parts(o.items,o.picks,o.gold)])])}
    })
    edition.featCases=featCases(edition,sample.suggests,choices,buildCharacterData,spellRules)
    console.log(edition.version,edition.featCases.length,'feat assembly cases')
    edition.possessions=possessionCases(edition,pool,equipment,backgroundRules,buildCharacterData,sample.suggests)
    console.log(edition.version,edition.possessions.length,'inventory cases')
    console.log(edition.version,edition.kits.length,'kits',edition.kits.flatMap(k=>k.groups.flatMap(g=>g[1])).length,'branches')
  }
  const opening=await wizardOpening(server)
  for(const edition of sample.editions){
    edition.cases=vectors(edition,buildCharacterData,grantedSpellsAt,sample.suggests,spellRules,opening(edition,sample.suggests),equipment,backgroundRules)
    const withHp=edition.cases.filter(row=>row.opened.maximum!==row.hp).length
    const withDefenses=edition.cases.filter(row=>row.opened.defenses.length).length
    console.log(edition.version,withHp,'different HP maxima,',withDefenses,'cases with defenses on opening')
  }
  for(const edition of sample.editions)edition.advancement=await advancementVectors(server,edition)
  sample.redCases=await redVectors(server,sample.red)
  sample.vampire=await vampireVectors(server)
  await fs.writeFile(path.join(output,'matrix.json'),JSON.stringify(sample))
} finally { await server.close() }
