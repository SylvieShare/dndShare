import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { runInNewContext } from 'node:vm'
import { registerHooks } from 'node:module'

const [input, output] = process.argv.slice(2)
const { PLAYER_RULE_ARTICLES } = await import(pathToFileURL(join(input, 'lib/playerRuleArticles.js')))
function sections(file) {
  const page = readFileSync(join(input, 'pages', file), 'utf8')
  const literal = page.match(/const sections = (\[[\s\S]*?\n\]);?\s*<\/script>/)?.[1]
  if (!literal) throw new Error('Sections missing in ' + file)
  return runInNewContext(literal, Object.create(null), { timeout: 500 })
}

const books = {
  '2014': PLAYER_RULE_ARTICLES,
  '2024': [{ slug: 'changes', title: 'Правила 2024', sections: sections('ViewDnd5e2024Rules.vue') }],
  'red': [{ slug: 'red', title: 'Памятка игрока', sections: sections('ViewCyberpunkRedRules.vue') }],
}
// Read the same educational examples as Vue. Export data only, leaving component references behind.
function examples(file, constant) {
  const page = readFileSync(join(input,'visuals',file+'Visual.vue'),'utf8')
  const literal = page.match(new RegExp('const '+constant+' = (\\[[\\s\\S]*?\\n\\])'))?.[1]
  if (!literal) throw new Error('Missing rule samples in '+file)
  const data = literal.replace(/\b(icon|image): (?:path\('[\w-]+'\)|\w+)(?=,)/g, '$1: null')
  return runInNewContext(data, Object.create(null), {timeout: 500})
}
const {COMBAT_ACTION_SUGGEST_TYPE_ID, officialCombatActions} =
  await import(pathToFileURL(join(input,'lib/combatActions.js')))
const actions = readFileSync(join(input,'lib/combatActions.js'),'utf8')
  .match(/const ACTION_ORDER = (\[[\s\S]*?\n\])/)[1]
const codes = runInNewContext(actions, Object.create(null), {timeout: 500})
const visuals = {
  'game-loop': examples('GameLoop','steps'),
  'character-sheet': examples('CharacterSheet','tiles'),
  'health-flow': examples('HealthFlow','states'),
  conditions: examples('Conditions','conditions'),
  spellcasting: examples('Spellcasting','checks'),
  'combat-actions': {type:COMBAT_ACTION_SUGGEST_TYPE_ID, codes:officialCombatActions(codes.map(code=>({code}))).map(r=>r.code)},
}
for (const article of books['2014']) for (const section of article.sections) {
  if (visuals[section.visual]) section.samples = visuals[section.visual]
}
mkdirSync(output, { recursive: true })
for (const [key, articles] of Object.entries(books)) {
  if (!articles.length || articles.some(article => !article.sections.length)) throw new Error('Missing rules ' + key)
  writeFileSync(join(output, 'rules-' + key + '.json'), JSON.stringify(articles))
}

// Resolve only the two Vite imports used by the shared editorial reference.
// No Vue runtime or remote request is needed to read the exported cards.
const actionsUrl=pathToFileURL(join(input,'../../character-editor/lib/basicActions.js')).href
const rulesUrl=pathToFileURL(join(input,'../../../shared/lib/dndRules.js')).href
const hooks=registerHooks({
  resolve(specifier,context,next) {
    if (context.parentURL===actionsUrl && specifier==='@/shared/lib/dndRules') return {shortCircuit:true,url:rulesUrl}
    if (context.parentURL===rulesUrl && specifier==='./dndStats') return {shortCircuit:true,url:new URL('./dndStats.js',rulesUrl).href}
    return next(specifier,context)
  }
})
try {
  const {basicActions,turnParts,improvisedAction,basicActionSources}=await import(actionsUrl)
  for(const version of ['2014','2024']){
    const entries=[...turnParts,...basicActions(version),improvisedAction]
    if(turnParts.length!==4 || entries.length<14 || new Set(entries.map(row=>row.id)).size!==entries.length ||
      entries.some(row=>!row.title || !row.summary || !row.details?.length || !row.cost) ||
      !basicActionSources[version]?.startsWith('https://www.dndbeyond.com/')) throw Error('Incomplete action reference '+version)
    writeFileSync(join(output,'turn-'+version+'.json'),JSON.stringify({entries,source:basicActionSources[version]}))
  }
}finally{hooks.deregister()}

const settings = join(input, '../../character-editor/settings')
const dnd = readFileSync(join(settings, 'dnd/creation/startingEquipment.js'), 'utf8')
const profiles = dnd.slice(dnd.indexOf('const SIMPLE_MELEE'), dnd.indexOf('const ALIASES'))
const equipment = runInNewContext(profiles + '\nPROFILES', Object.create(null), { timeout: 500 })
const aliasTable = dnd.match(/const ALIASES = (\{[\s\S]*?\n\})/)
if (!aliasTable) throw new Error('Missing starting equipment aliases')
const aliases = runInNewContext('(' + aliasTable[1] + ')', Object.create(null), {timeout: 500})
for (const key of Object.keys(equipment)) {
  if (!aliases[key]?.length) throw new Error('Missing aliases for ' + key)
}
const wizard = readFileSync(join(settings, '../../character-list/composables/useDndCreateWizard.js'), 'utf8')
const standardLanguages = JSON.parse(wizard.match(/const STANDARD_LANG_IDS = (\[[\d,\s]+\])/)?.[1] || 'null')
if (!standardLanguages?.length) throw new Error('Missing standard languages')
const shop = readFileSync(join(settings,'dnd/creation/startingShop.js'), 'utf8')
const table = shop.match(/const STARTING_WEALTH = (\{[\s\S]*?\n\})/)
if (!table) throw new Error('Missing starting wealth')
const wealth = runInNewContext('(' + table[1] + ')', Object.create(null), { timeout: 500 })
const persona = readFileSync(join(settings,'../../character-list/components/wizard/steps/StepPersona.vue'),'utf8')
const hints = persona.match(/const RACE_HINTS = (\[[\s\S]*?\n\])/u)
if (!hints) throw Error('Missing race hints')
const appearance = runInNewContext(hints[1], Object.create(null), {timeout:500}).flatMap(([pattern,fields]) => {
  if(!/^[а-яё|]+$/iu.test(pattern.source)) throw Error('Unsupported race hint pattern '+pattern)
  return pattern.source.split('|').map(name=>({name,fields}))
}).sort((a,b)=>b.name.length-a.name.length)
writeFileSync(join(output,'creation.json'), JSON.stringify({equipment,wealth,aliases,standardLanguages,appearance}))

const red = name => import(pathToFileURL(join(settings, 'cyberpunk-red', name + '.js')))
const {RED_STATS, RED_ROLES, RED_SKILLS, RED_SKILL_GROUPS} = await red('catalogue')
const {redStatsFromRolls, redInitialSkills, assembleRedBaseDocument, RED_CORE_PROFILE} = await red('creation')
const {RED_STARTING_KITS, RED_KIT_HUMANITY, redKitRows} = await red('startingKits')
const {RED_LIFEPATH_FIELDS, RED_ROLE_LIFEPATH} = await red('lifepath')
const {RED_BASIC_SKILLS} = await red('creationTables')
const {RED_ROLE_DESCRIPTIONS} = await red('roleInfo')
const {RED_ROLE_OVERVIEWS, RED_SKILL_DESCRIPTIONS} = await red('descriptions')
const {redRoleBenefits,redWorkshop}=await red('roleRules')
const workshop=[20,50,100,500,1000,5000].map(price=>({price,...redWorkshop(price)}))
const templates = RED_ROLES.map(({key,name}) => {
  const draft = {name:'', method:'streetrat', role:key, statRolls:[1],
      stats:redStatsFromRolls(key,'streetrat',[1]), skills:redInitialSkills(key,'streetrat',{nativeLanguage:'Русский'})}
  const doc = assembleRedBaseDocument(draft, {incomplete:true})
  const tables = Array.from({length:10}, (_,i)=>redStatsFromRolls(key,'streetrat',[i+1]))
  const rows = RED_STARTING_KITS[key]
  const choices = Object.fromEntries(rows.filter(r=>r.choice).map(row=>[row.choice,0]))
  const defaultKit = redKitRows(key, choices)
  const fixed = rows.reduce((count,row)=>count+(row.choice?row.options[0].length:1),0)
  const kit = [...defaultKit.slice(0,defaultKit.length-fixed), ...rows]
  if (!kit.length || !RED_ROLE_DESCRIPTIONS[key]) throw Error('Missing RED role data for '+key)
  return {key,name,tables,kit,benefits:Array.from({length:10},(_,i)=>redRoleBenefits({key,rank:i+1})),humanity:RED_KIT_HUMANITY[key],life:RED_ROLE_LIFEPATH[key],
    overview:RED_ROLE_OVERVIEWS[key],description:RED_ROLE_DESCRIPTIONS[key],doc:JSON.parse(JSON.stringify(doc,(field,value)=>field==='uid' ? '' : value))}
})
writeFileSync(join(output,'red.json'),JSON.stringify({
  stats:RED_STATS,skills:RED_SKILLS.map(skill=>({...skill,description:RED_SKILL_DESCRIPTIONS[skill.key]})),templates,workshop,groups:RED_SKILL_GROUPS,
  lifepath:RED_LIFEPATH_FIELDS,required:RED_BASIC_SKILLS,profile:RED_CORE_PROFILE,
}))
