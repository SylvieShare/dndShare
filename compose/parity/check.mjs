import fs from 'node:fs'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import {wizardScenes} from '../scripts/wizard-review.mjs'
import {cases} from '../scripts/visual-cases.mjs'
import {areas, scenarios, evidence, features} from './registry.mjs'

const root = fileURLToPath(new URL('../../', import.meta.url))
const read = file => fs.readFileSync(path.join(root,file),'utf8')
const words = s => s?.split(/\s+/).filter(Boolean) ?? []
const ui = 'compose/shared/src/commonMain/kotlin/ru/dndshare/preview/'
const sheet = read(ui+'characters/SheetChrome.kt')
function members(name,prefix='') {
  const block = sheet.split('enum class '+name+'(')[1]?.split('{')[1]?.split(/[;}]/)[0]
  if (!block) throw Error('Cannot read '+name)
  return [...block.matchAll(/^\s*(\w+)\("/gm)].map(m=>prefix+m[1])
}
const scripts = fs.readdirSync(path.join(root,'compose/scripts'))
const keys = (file,re) => [...read(file).matchAll(re)].map(m=>m[1])
const dirs = dir => fs.readdirSync(path.join(root,dir),{withFileTypes:true}).filter(x=>x.isDirectory()).map(x=>x.name)
const baseline = JSON.parse(read('compose/parity/vue-contract.json'))
export const inventory = {
  vue: baseline.vue,
  ui: dirs(ui),
  routes: baseline.routes,
  smoke: scripts.filter(x=>x.endsWith('-smoke.mjs')).map(x=>x.slice(0,-10)),
  scenes: [...Object.keys(wizardScenes),...cases.map(([key])=>key),
    ...keys('compose/scripts/character-states.mjs',/await capture\('([^']+)'/g),
    ...keys('compose/scripts/review-scenes.mjs',/await save\(page,'([^']+)'/g)],
  sheet: [...members('SheetTab'),...members('HeaderMetric','@')],
}

export function validate(groups=areas, entries=scenarios, proofs=evidence, expected=inventory) {
  const errors = []
  const ids = new Set()
  const linked = new Set()
  for (const [area,group] of Object.entries(groups)) {
    if (!Array.isArray(group) || group.length!==6) errors.push('Incomplete architecture '+area)
    for (const route of words(group[5])) {
      if (linked.has(route)) errors.push('Ambiguous route owner '+route)
      linked.add(route)
    }
  }
  const exceptions=JSON.parse(read('design/visual-exceptions.json')).exceptions
  const approved=new Set(exceptions.filter(row=>['compose-dnd-sheet','compose-sheets'].includes(row.feature)).flatMap(row=>row.states))
  for (const name of baseline.roots) if (!Object.values(groups).some(group=>group[2]===name))
    errors.push('Untracked Vue root '+name)
  const coverage = {routes:[],smoke:[],scenes:[],sheet:[],vue:[],ui:[]}
  for (const [area,list] of Object.entries(features)) {
    if (!Object.hasOwn(groups,area)) errors.push('Orphan feature '+area)
    coverage.vue.push(...words(list))
  }
  const exists = location => {
    if (!location || !fs.existsSync(path.join(root,location))) errors.push('Missing source '+location)
  }
  for (const [key,[name,ref,vue,view,owner,routes]] of Object.entries(groups)) {
    if (!name || !ref || !entries.some(([id])=>id.startsWith(key+'.'))) errors.push('Empty area '+key)
    if (['sheet','dice','systems'].includes(key) && ref!=='Новый лист') errors.push('Wrong sheet baseline '+key)
    if (!baseline.roots.includes(vue)) errors.push('Unknown Vue source '+vue)
    exists(ui+view)
    if (view.includes("/")) coverage.ui.push(view.split("/")[0])
    const [module,...parts]=owner.split('/')
    exists('compose/'+module+'/src/commonMain/kotlin/ru/dndshare/'+(module==='rules'?'client/':'data/')+parts.join('/')+(module==='rules'?'':'.kt'))
    coverage.routes.push(...words(routes))
  }
  for (const [id,p,status,goal,smoke,scenes,tabs] of entries) {
    const group=id.split('.')[0]
    if (!Object.hasOwn(groups,group) || ids.has(id) || !/^[a-z]+\.[a-z0-9-]+$/.test(id)) errors.push('Unknown or duplicate ID '+id)
    ids.add(id)
    if (![1,2,3].includes(p) || !/^[?~+-]{4}$/.test(status) || !goal?.trim()) errors.push('Invalid entry '+id)
    if (!smoke && !scenes && !Object.hasOwn(proofs,id)) errors.push("No checks "+id)
    if (tabs && group!=='sheet') errors.push('Wrong sheet owner '+id)
    for (const [i,c] of [...status].entries()) {
      const proof = proofs[id]?.[i]
      if (c==='+' && !proof?.length) errors.push('Missing evidence '+id+' / '+i)
      if (proof) for (const file of proof) {
        if (!file || path.isAbsolute(file) || file.split(/[\\/]/).includes('..') || !fs.statSync(path.join(root,file),{throwIfNoEntry:false})?.isFile())
          errors.push('Invalid evidence '+id+' '+file)
      }
    }
    if (groups[group]?.[1]==='Новый лист') for(const scene of words(scenes)){
      if (scene!=='print' && !approved.has(scene)) errors.push('Missing sheet decision '+scene)
    }
    coverage.smoke.push(...words(smoke))
    coverage.scenes.push(...words(scenes))
    coverage.sheet.push(...words(tabs))
  }
  for (const id of Object.keys(proofs)) if (!ids.has(id)) errors.push('Orphan evidence '+id)
  for (const [key,required] of Object.entries(expected)) {
    if (!required.length) errors.push('Empty inventory '+key)
    for (const name of required) if (!coverage[key].includes(name)) errors.push('Untracked '+key+' '+name)
    for (const name of coverage[key]) if (!required.includes(name)) errors.push('Stale '+key+' '+name)
  }
  return errors
}

export function check() {
  const errors=validate()
  if (errors.length) throw Error(errors.join('\n'))
  console.log('Parity registry: '+scenarios.length+' scenarios, '+Object.keys(areas).length+' areas. '+
    Object.entries(inventory).map(([k,v])=>k+' '+v.length).join(', '))
}
if (path.resolve(process.argv[1]||'')===fileURLToPath(import.meta.url)) {
  check()
  if (process.argv.includes('--compare-vue')) await import('./compare-vue-inputs.mjs')
}
