import {test} from 'node:test'
import assert from 'node:assert/strict'
import {validate,inventory} from './check.mjs'
import {areas,scenarios,evidence} from './registry.mjs'

test('the checked-in registry covers source inventories',()=>assert.deepEqual(validate(),[]))
test('wizard migration keeps both the Vue inventory and real client checks',()=>{
  const sources=evidence['sync.wizard-import'][0]
  for(const name of ['compare-vue-inputs.mjs','switch-wizards.mjs','CreationRestartTest.kt']){
    assert.ok(sources.some(source=>source.endsWith('/'+name)),name)
  }
})
for(const domain of Object.keys(inventory)) test('new '+domain+' requires a scenario',()=>{
  const changed={...inventory,[domain]:[...inventory[domain],'added']}
  assert.ok(validate(undefined,undefined,undefined,changed).includes('Untracked '+domain+' added'))
})
test('RED role, life, attributes, skills, shop and preview have comparison coverage',()=>{
  for (const [section,keys] of Object.entries({
    role:['red-roles','red-role-detail'],life:['red-life-filled'],
    skills:['streetrat','edgerunner','complete'].map(method=>'red-ranks-'+method),
    finish:['red-ready-sheet','red-preview-sheet'],
    shop:['red-shop','red-kit','red-budgets','red-missing-base'],
    stats:['red-modes',...['streetrat','edgerunner','complete'].map(method=>'red-attributes-'+method)],
  })){
    const scenes=scenarios.find(row=>row[0]==='redcreate.'+section)[5].split(' ')
    for(const key of keys)assert.ok(scenes.includes(key),key)
  }
})
test('identity and read-only previews have separate comparisons in both editions',()=>{
  for(const [scenario,part] of [['wizard.persona','identity'],['wizard.save','preview']]){
    const scenes=scenarios.find(row=>row[0]===scenario)[5].split(' ')
    for(const version of ['2014','2024'])assert.ok(scenes.includes('profile-'+part+'-'+version))
  }
})
test('ability and shop comparisons include the two restored editions',()=>{
  for(const name of ['stats','shop']){
    const scenes=scenarios.find(row=>row[0]==='wizard.'+name)[5].split(' ')
    for(const version of ['2014','2024'])assert.ok(scenes.includes('profile-'+name+'-'+version))
  }
})
test('the 2024 bonus editor is visible before the score stage',()=>{
  const keys=scenarios.find(row=>row[0]==='wizard.stats')[5].split(' ')
  assert.ok(keys.includes('profile-bonuses-2024'))
})
test('background and gear comparisons are tracked for each edition',()=>{
  for(const [scenario,part] of [['wizard.profiles','equipment'],['wizard.background','background']]){
    const scenes=scenarios.find(row=>row[0]===scenario)[5].split(' ')
    for(const version of ['2014','2024'])assert.ok(scenes.includes('profile-'+part+'-'+version))
  }
})
test('origin and class scenes cover both rules editions',()=>{
  for(const name of ['origin','class']){
    const scenes=scenarios.find(row=>row[0]==='wizard.'+name)[5].split(' ')
    for(const version of ['2014','2024'])assert.ok(scenes.includes('profile-'+name+'-'+version))
  }
})
test('wizard choice comparisons remain linked to both stages',()=>{
  for(const [id,keys] of [['wizard.feat',['dnd-feats']],['wizard.spells',['dnd-spells','dnd-spell-preview']]]){
    const scenes=scenarios.find(row=>row[0]===id)[5].split(' ')
    for(const key of keys)assert.ok(scenes.includes(key),id+' '+key)
  }
})
test('weapon picker comparisons cover list, filters and detail',()=>{
  const keys=scenarios.find(row=>row[0]==='books.picker')[5].split(' ')
  for(const key of ['pick-weapon','pick-filter','pick-detail'])assert.ok(keys.includes(key),key)
})
test('sheet control comparisons stay assigned to their own scenarios',()=>{
  for (const [key, controls] of Object.entries({
    'sheet.hp':['health'],
    'sheet.metrics':['armor','speed','initiative','proficiency','dice','states'],
    'dice.roll':['roll'],
  })) {
    const scenes=scenarios.find(row=>row[0]===key)[5].split(' ')
    for(const control of controls) assert.ok(scenes.includes('sheet-'+control),key+' '+control)
  }
})
test('new sheet design is authoritative',()=>{
  const altered=structuredClone(areas)
  altered.sheet[1]='Vue'
  assert.ok(validate(altered).includes('Wrong sheet baseline sheet'))
})
test('completion cannot be inferred from smoke coverage',()=>{
  const changed=structuredClone(scenarios)
  const start=changed.find(([key])=>key==='shell.start')
  assert.ok(start[4])
  start[2]='++++'
  const missing=validate(undefined,changed,{}).filter(x=>x.startsWith('Missing evidence shell.start / '))
  assert.equal(missing.length,4)
})
test('reject duplicate scenarios and broken references',()=>{
  const changed=structuredClone(scenarios)
  changed.push([...changed[0]])
  changed[0][4]='gone'
  assert.ok(validate(undefined,changed).includes('Stale smoke gone'))
  assert.ok(validate(undefined,changed).some(x=>x.includes('duplicate ID')))
})
test('evidence can be checked without either legacy source tree',()=>{
  const changed=structuredClone(evidence)
  changed['sheet.stats'][1]=['frontend/package-lock.json','native/androidApp/build.gradle.kts']
  const errors=validate(areas,scenarios,changed)
  assert.equal(errors.filter(error=>error.startsWith('Evidence requires a legacy checkout sheet.stats ')).length,2)
})

test('an evidence reference must identify a file inside the project',()=>{
  const changed=structuredClone(scenarios)
  changed[0][2]='+???'
  for(const file of ['compose','../README.md','missing-file']){
    const proof={[changed[0][0]]:{0:[file]}}
    assert.ok(validate(areas,changed,proof).some(x=>x.startsWith('Invalid evidence')))
  }
})
test('every page has one owning area',()=>{
  const changed=structuredClone(areas)
  changed.account[5]+=' /chars'
  assert.ok(validate(changed).includes('Ambiguous route owner /chars'))
})

import {readiness} from './readiness.mjs'
test('release plan partitions every area and counts only clean pairs',()=>{
  const rows=[['wizard.test',1,'~+??','Example','','wizard']]
  const shots=[390,834,1440].flatMap(width=>[0,1].map(client=>({key:'wizard',width,client,warnings:[]})))
  const stage=()=>readiness(areas,rows,shots).find(r=>r.total)
  assert.deepEqual(stage().gaps,[])
  assert.equal(stage().p1,1)
  shots[3].warnings.push('failed')
  assert.deepEqual(stage().gaps,['wizard.test'])
  assert.throws(()=>readiness({...areas,unknown:[]},rows,shots))
  assert.equal(readiness(areas,scenarios,[]).reduce((n,r)=>n+r.total,0),scenarios.length)
})

test('replacing a legacy route owner requires an explicit baseline update',()=>{
  const changed=structuredClone(areas)
  changed.sheet[2]='features/unknown'
  assert.ok(validate(changed).includes('Unknown Vue source features/unknown'))
})

test('visual audit distinguishes missing scenarios, missing evidence and warnings',()=>{
  const rows=[['sheet.none',1,'~~~~'],['sheet.unseen',1,'~~~~','','','other'],
    ['sheet.one',1,'~~~~','','','sheet'],['sheet.two',1,'~~~~','','','sheet other']]
  const shots=[390,834,1440].flatMap(width=>[0,1].map(client=>({key:'sheet',width,client,warnings:[]})))
  const audit=()=>readiness(areas,rows,shots).find(r=>r.total)
  assert.deepEqual(Object.values(audit().visual).map(c=>c.state),['unassigned','absent','complete','partial'])
  assert.deepEqual(audit().visual['sheet.two'].missing,['other · 390','other · 834','other · 1440'])
  assert.equal(audit().open,4)
  shots[0].warnings.push('worker')
  assert.equal(audit().visual['sheet.one'].state,'flagged')
  assert.deepEqual(audit().visual['sheet.two'].warnings,['sheet · 390'])
  assert.equal(audit().gaps.length,4)
})

import {brief} from './brief.mjs'
test('working summary points to the same entry points as the registry',()=>{
  const text=brief('sheet.hp')
  assert.match(text,/sheet\.hp P1/)
  assert.match(text,/compose\/shared\/.*\/characters\/SheetPage\.kt/)
  assert.match(text,/compose\/rules\/.*\/client\/character/)
  assert.match(text,/dnd-controls/)
  assert.match(brief('party'),/party\.events/)
  assert.match(brief(),/Разделы:/)
  assert.throws(()=>brief('unregistered'),/Unknown area/)
})

test('V20 creation covers the legacy modal, the extended form and image recovery',()=>{
  const row=scenarios.find(([key])=>key==='heroes.v20')
  for(const key of ['v20-empty','v20-named'])assert.ok(row[5].split(' ').includes(key))
  assert.ok(row[4].split(' ').includes('v20-creation'))
  assert.ok(evidence['heroes.v20'][3].includes('compose/scripts/v20-browser-input.mjs'))
  assert.ok(evidence['heroes.v20'][1].includes('compose/scripts/android-v20-creation.mjs'))
})

test('creation and access link to real HTTP and database checks',()=>{
  for (const id of ['heroes.access','heroes.v20','wizard.save']){
    const sources=Object.values(evidence[id]).flat()
    assert.ok(sources.includes('compose/scripts/creation-postgres.mjs'),id)
  }
  assert.ok(evidence['heroes.access'][0].includes('compose/scripts/shared-sheet-postgres.mjs'))
  assert.ok(evidence['heroes.v20'][1].some(file=>file.endsWith('/CreationDocumentTest.kt')))
})

test('rollout and standalone checks cover two real release directories',()=>{
  for(const id of ['shell.rollout','shell.standalone'])
    assert.ok(evidence[id][0].includes('scripts/release/standalone-transition.mjs'),id)
})

test('profile and outbox checks cover the browser connection lifecycle',()=>{
  for(const id of ['account.login','sync.queue'])
    assert.ok(evidence[id][1].includes('compose/scripts/record-connection.test.mjs'),id)
})
