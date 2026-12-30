import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {createsCharacter} from './wizard-requests.mjs'

const rules=JSON.parse(readFileSync(new URL('../shared/content/rules/red.json',import.meta.url)))
const methods={edgerunner:'Эджраннер',complete:'Полный пакет',streetrat:'Уличная крыса'}

// Compute a legal allocation from the published catalogue, independently of RedCore.
// Meter zero belongs to the free language. Other meters follow the displayed group order.
export function journeyPlan(template,method){
  const basic=template.doc.values.skills.filter(s=>s.key!=='language'||s.specialization==='Streetslang')
  const ranks=Object.fromEntries(method==='complete'?rules.required.map(key=>[key,2]):
    basic.map(s=>[s.key,method==='streetrat'?s.rank:2]))
  const skills=Object.keys(rules.groups).flatMap(group=>rules.skills.filter(s=>s.groupKey===group &&
    (method==='complete'||Object.hasOwn(ranks,s.key))))
  let left=rules.profile.skillBudget-skills.reduce((sum,s)=>sum+(ranks[s.key]||0)*s.costMultiplier,0)
  const edits=[]
  if(method!=='streetrat'){
    for(const [i,s] of skills.entries()){
      const current=ranks[s.key]||0
      const extra=Math.min(rules.profile.skillMax-current,Math.floor(left/s.costMultiplier))
      if(extra<=0 || s.key==='martial-arts')continue
      ranks[s.key]=current+extra
      edits.push({index:i+1,key:s.key,rank:ranks[s.key]})
      left-=extra*s.costMultiplier
    }
    assert.equal(left,0)
  }
  return {role:template.key,title:template.name,name:'Пилот '+template.name,method,methodTitle:methods[method],edits,ranks}
}

export async function redJourneys({run,configure,heroes,requests,onlyRole,onlyMethod}){
  const roles=rules.templates.filter(t=>!onlyRole||t.key===onlyRole)
  const choices=Object.keys(methods).filter(m=>!onlyMethod||m===onlyMethod)
  assert.ok(roles.length && choices.length)
  for(const template of roles)for(const method of choices){
    const plan=journeyPlan(template,method)
    configure(plan)
    const before=new Set(heroes.keys()),start=requests.length
    console.log('Starting',template.key,method)
    const result=await run()
    if(!result.includes("OK (1 test)"))console.error(requests.slice(start).slice(-10))
    assert.match(result,/OK \(1 test\)/,result)
    const added=[...heroes.keys()].filter(key=>!before.has(key))
    assert.equal(added.length,1)
    const calls=requests.slice(start)
    assert.equal(calls.filter(createsCharacter).length,1)
    assert.ok(calls.includes('GET /char/'+added[0]+'/sessions'))
    const {values:v}=heroes.get(added[0]).data
    assert.equal(v.identity.handle,plan.name)
    assert.equal(v.roles[0].key,template.key)
    assert.equal(v.creation.complete,true)
    assert.equal(v.creation.method,method)
    const rolls=v.creation.statRolls
    assert.equal(rolls.length,method==='complete'?0:method==='streetrat'?1:rules.stats.length)
    assert.ok(rolls.every(n=>Number.isInteger(n)&&n>=1&&n<=10))
    if(rolls.length){
      assert.deepEqual(v.stats,Object.fromEntries(rules.stats.map(({key},i)=>
        [key,template.tables[rolls[method==='streetrat'?0:i]-1][key]])))
      assert.ok(v.inventory.entries.length>0)
    }else assert.equal(Object.values(v.stats).reduce((a,b)=>a+b,0),rules.profile.statBudget)
    const native=s=>s.key==='language'&&s.specialization==='Русский'
    assert.equal(v.skills.filter(native).length,1)
    assert.equal(v.skills.find(native).rank,4)
    assert.equal(v.skills.find(s=>s.key==='local-expert').specialization,'Порт')
    assert.equal(v.skills.length,Object.keys(plan.ranks).length+1)
    assert.deepEqual(Object.fromEntries(v.skills.filter(s=>!native(s)).map(s=>[s.key,s.rank])),plan.ranks)
    console.log('Verified',template.key,method,plan.edits.length,'skill changes')
  }
}
