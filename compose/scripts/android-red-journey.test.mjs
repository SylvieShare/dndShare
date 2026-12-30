import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {journeyPlan,redJourneys} from './android-red-journey.mjs'

const rules=JSON.parse(readFileSync(new URL('../shared/content/rules/red.json',import.meta.url)))
const costs=new Map(rules.skills.map(s=>[s.key,s.costMultiplier]))

test('all Android journeys spend exactly the published skill budget with legal ranks',()=>{
  assert.equal(rules.templates.length,10)
  for(const t of rules.templates)for(const method of ['streetrat','complete','edgerunner']){
    const plan=journeyPlan(t,method)
    const minimum=method==='complete'?rules.required:t.doc.values.skills.map(s=>s.key)
    const updates=new Set()
    let spent=0
    for(const [key,rank] of Object.entries(plan.ranks)){
      assert.ok(costs.has(key))
      assert.ok(Number.isInteger(rank)&&rank>=1&&rank<=rules.profile.skillMax)
      if(method!=='complete')assert.ok(minimum.includes(key))
      spent+=rank*costs.get(key)
    }
    for(const key of minimum)assert.ok(plan.ranks[key]>=2)
    for(const {key,index,rank} of plan.edits){
      assert.ok(index>0&&!updates.has(index))
      updates.add(index)
      assert.equal(plan.ranks[key],rank)
    }
    assert.equal(spent,rules.profile.skillBudget)
    assert.equal(updates.size===0,method==='streetrat')
  }
})

test('unknown role and method never succeed with zero journeys',async()=>{
  for(const filter of [{onlyRole:'absent'},{onlyMethod:'absent'}])
    await assert.rejects(redJourneys(filter),assert.AssertionError)
})

test('duplicate writes are rejected even with a single character and successful instrumentation',async()=>{
  const heroes=new Map(),requests=[]
  await assert.rejects(redJourneys({
    onlyRole:'solo',onlyMethod:'complete',heroes,requests,configure:()=>{},
    run:async()=>{
      heroes.set('one',{})
      requests.push('POST /chars','PUT /chars/creation/one','GET /char/one/sessions')
      return 'OK (1 test)'
    },
  }),error=>error instanceof assert.AssertionError && error.actual===2 && error.expected===1)
})
