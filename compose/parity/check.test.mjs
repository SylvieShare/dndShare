import {test} from 'node:test'
import assert from 'node:assert/strict'
import {validate,inventory} from './check.mjs'
import {areas,scenarios} from './registry.mjs'

test('the checked-in registry covers source inventories',()=>assert.deepEqual(validate(),[]))
for(const domain of Object.keys(inventory)) test('new '+domain+' requires a scenario',()=>{
  const changed={...inventory,[domain]:[...inventory[domain],'added']}
  assert.ok(validate(undefined,undefined,undefined,changed).includes('Untracked '+domain+' added'))
})
test('new sheet design is authoritative',()=>{
  const altered=structuredClone(areas)
  altered.sheet[1]='Vue'
  assert.ok(validate(altered).includes('Wrong sheet baseline sheet'))
})
test('completion cannot be inferred from smoke coverage',()=>{
  const changed=structuredClone(scenarios)
  changed[0][2]='++++'
  assert.equal(validate(undefined,changed).filter(x=>x.startsWith('Missing evidence')).length,4)
})
test('reject duplicate scenarios and broken references',()=>{
  const changed=structuredClone(scenarios)
  changed.push([...changed[0]])
  changed[0][4]='gone'
  assert.ok(validate(undefined,changed).includes('Stale smoke gone'))
  assert.ok(validate(undefined,changed).some(x=>x.includes('duplicate ID')))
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
