import test from 'node:test'
import assert from 'node:assert/strict'
import {startupSummary} from './startup-results.mjs'

const measurements=()=>['cold','warm'].flatMap(phase=>['before','after'].flatMap(client=>
  (client==='before'?[600,630,690,720]:[620,590,680,600]).map((ms,i)=>({
    name:client+'-chars-'+phase+'-'+(i+1),ms,api:true,errors:[],modulesEnd:90,shellRemoved:200,
    auth:{start:120,end:250},content:{start:300,end:750},
    timings:[{path:'/api/sources'},{path:'/api/chars'}],
  }))))

test('pairs alternating samples by client and repetition and reports overlapping work',()=>{
  const results=startupSummary(measurements().reverse(),['chars'],4)
  const warm=results['chars-warm']
  assert.equal(warm.before.stable,660)
  assert.equal(warm.after.stable,610)
  assert.equal(warm.medianPairedChange,-25)
  assert.equal(warm.faster,3)
  assert.equal(warm.after.sourceRequests,1)
  assert.ok(warm.after.stable<warm.after.dataEnd)
})
test('a missing pair, error or absent stable frame cannot improve the reported time',()=>{
  for(const change of [r=>r.pop(),r=>{r[0]=r[1]},r=>{r[0].ms=null},r=>r[0].errors.push('failed')]){
    const rows=measurements()
    change(rows)
    assert.throws(()=>startupSummary(rows,['chars'],4))
  }
})
