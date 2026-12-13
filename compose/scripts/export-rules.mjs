import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { runInNewContext } from 'node:vm'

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
mkdirSync(output, { recursive: true })
for (const [key, articles] of Object.entries(books)) {
  if (!articles.length || articles.some(article => !article.sections.length)) throw new Error('Missing rules ' + key)
  writeFileSync(join(output, 'rules-' + key + '.json'), JSON.stringify(articles))
}

const settings = join(input, '../../character-editor/settings')
const dnd = readFileSync(join(settings, 'dnd/creation/startingEquipment.js'), 'utf8')
const profiles = dnd.slice(dnd.indexOf('const SIMPLE_MELEE'), dnd.indexOf('const ALIASES'))
const equipment = runInNewContext(profiles + '\nPROFILES', Object.create(null), { timeout: 500 })
if (Object.keys(equipment).length < 12) throw new Error('Incomplete starting profiles')
const shop = readFileSync(join(settings,'dnd/creation/startingShop.js'), 'utf8')
const table = shop.match(/const STARTING_WEALTH = (\{[\s\S]*?\n\})/)
if (!table) throw new Error('Missing starting wealth')
const wealth = runInNewContext('(' + table[1] + ')', Object.create(null), { timeout: 500 })
writeFileSync(join(output,'creation.json'), JSON.stringify({equipment,wealth}))

const red = name => import(pathToFileURL(join(settings, 'cyberpunk-red', name + '.js')))
const {RED_STATS, RED_ROLES, RED_SKILLS} = await red('catalogue')
const {redStatsFromRolls, redInitialSkills, assembleRedBaseDocument} = await red('creation')
const templates = RED_ROLES.map(({key,name}) => {
  const draft = {name:'', method:'streetrat', role:key, statRolls:[1],
      stats:redStatsFromRolls(key,'streetrat',[1]), skills:redInitialSkills(key,'streetrat',{nativeLanguage:'Русский'})}
  const doc = assembleRedBaseDocument(draft, {incomplete:true})
  const tables = Array.from({length:10}, (_,i)=>redStatsFromRolls(key,'streetrat',[i+1]))
  return {key,name,tables,doc:JSON.parse(JSON.stringify(doc,(field,value)=>field==='uid' ? '' : value))}
})
writeFileSync(join(output,'red.json'),JSON.stringify({stats:RED_STATS,skills:RED_SKILLS,templates}))
