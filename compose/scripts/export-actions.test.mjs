import test from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {createHash} from 'node:crypto'

// Ordered entries and source links checked against basicActions.js at ed07cd191.
const actions={
  '2014':'1d25b9080f3fca593f6383e0cc99b0889694c174a2d8bdfe9554d5f252bd72c9',
  '2024':'b829e7dbe6735710b8808efe18a1a7606cf317946b702bfe19378c352c8f2251',
}
for(const [edition,expected] of Object.entries(actions)){
  test('offline turn reference '+edition,()=>{
    const file=new URL('../shared/build/generated/playerRules/turn-'+edition+'.json',import.meta.url)
    const data=JSON.parse(readFileSync(file,'utf8'))
    assert.equal(data.entries.length,edition==='2014'?15:17)
    for (const id of ['study','influence']) assert.equal(data.entries.some(it=>it.id===id),edition==='2024')
    assert.equal(data.entries.slice(0,4).map(it=>it.id).join('/'),'action/movement/bonus/reaction')
    const digest=createHash('sha256').update(JSON.stringify(data)).digest('hex')
    assert.equal(digest,expected,'Review the turn text, order and source URL before accepting a new reference')
  })
}
