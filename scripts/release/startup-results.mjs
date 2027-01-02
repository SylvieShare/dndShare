import assert from 'node:assert/strict'

export function median(rows) {
  const values=rows.slice().sort((a,b)=>a-b)
  return (values[Math.floor((values.length-1)/2)]+values[Math.floor(values.length/2)])/2
}

// Absolute milestones overlap. In particular a cached page can paint before
// the list refresh returns, so differences of these medians are not CPU times.
export function startupSummary(results,destinations,count){
  const index=new Map(results.map(row=>[row.name,row]))
  assert.equal(results.length,count*destinations.length*4,'Incomplete startup run')
  const summary={}
  for(const screen of destinations)for(const phase of ['cold','warm']){
    const read=client=>Array.from({length:count},(_,i)=>{
      const name=[client,screen,phase,i+1].join('-')
      const row=index.get(name)
      assert.ok(row?.api && row.errors.length===0,'Missing successful sample '+name)
      assert.ok(Number.isFinite(row.ms) && row.ms>0,'No stable visual frame for '+name)
      return row
    })
    const before=read('before'),after=read('after')
    function milestones(rows){
      const metric=fn=>rows.every(r=>Number.isFinite(fn(r)))?median(rows.map(fn)):null
      return {
        stable:metric(r=>r.ms),modulesLoaded:metric(r=>r.modulesEnd),
        shellRemoved:metric(r=>r.shellRemoved),authStart:metric(r=>r.auth?.start),
        authEnd:metric(r=>r.auth?.end),dataStart:metric(r=>r.content.start),
        dataEnd:metric(r=>r.content.end),sourceRequests:metric(r=>r.timings.filter(t=>t.path==='/api/sources').length),
      }
    }
    const deltas=after.map((r,i)=>r.ms-before[i].ms)
    summary[screen+'-'+phase]={count,before:milestones(before),after:milestones(after),
      medianPairedChange:median(deltas),faster:deltas.filter(ms=>ms<0).length}
  }
  return summary
}
