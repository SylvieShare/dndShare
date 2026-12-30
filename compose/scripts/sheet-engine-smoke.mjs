import fs from 'node:fs'
import assert from 'node:assert/strict'

// Reboot the worker after the offline reload and run the very same vectors as Go.
export async function sheetEngineSmoke(page,mode='Offline') {
  const cases=JSON.parse(fs.readFileSync(new URL('../../internal/sheetrules/testdata/casting.json',import.meta.url)))
  const data=await page.evaluate(async rows=>Promise.all(rows.map(async ({values,effects,entry})=>{
    const response=await window.dndSheet(JSON.stringify({version:1,system:"DND5",values,effects,entries:{spell:entry}}))
    return JSON.parse(response)
  })),cases)
  for(const [index,result] of data.entries()){
    const {modifier,attack,calculated,save}=result.spells.spell
    assert.equal(result.version,1)
    assert.deepEqual([modifier,attack,calculated,save],cases[index].expected,cases[index].label)
  }
  const sheet=JSON.parse(fs.readFileSync(new URL('../../internal/sheetrules/testdata/profile.json',import.meta.url)))
  const {metrics,spells}=await page.evaluate(async input=>JSON.parse(await window.dndSheet(JSON.stringify(input))),sheet)
  assert.equal(metrics.stats.DEX.save.total,7)
  assert.equal(metrics.stats.DEX.skills['4'].total,15)
  assert.equal(metrics.stats.WIS.skills['10'].passive,17)
  assert.equal(metrics.defense.total,18)
  assert.equal(metrics.speed,60)
  assert.deepEqual(metrics.defense.movement,{bonuses:[4],multiplierIndex:6,exhaustionPenalty:5})
  assert.deepEqual(metrics.initiativeEffects,[1])
  assert.equal(metrics.initiative,8)
  assert.equal(metrics.maximum,34)
  assert.equal(spells.spark.save,16)
  console.log(mode,'sheet, skills, saves, HP, armor and movement matched server')
  const input=JSON.parse(fs.readFileSync(new URL('../../internal/sheetrules/testdata/advance.json',import.meta.url)))
  const {advance}=await page.evaluate(async data=>JSON.parse(await window.dndSheet(JSON.stringify(data))),input)
  assert.equal(advance.classes['11'].level,6)
  assert.equal(advance.classes['11'].improvement,true)
  assert.deepEqual(advance.classes['12'].missing,[['STR'],['CHA']])
  assert.equal(advance.health['10'][0],4)
  assert.equal(advance.health['10'][1],1)
  console.log(mode,'multiclass and level health matched Go')
  const night=JSON.parse(fs.readFileSync(new URL('../../internal/sheetrules/testdata/vampire.json',import.meta.url)))
  const {vampire}=await page.evaluate(async input=>JSON.parse(await window.dndSheet(JSON.stringify(input))),night)
  assert.equal(vampire.available,114)
  assert.equal(vampire.current,5)
  assert.equal(vampire.lastWound,4)
  assert.deepEqual(vampire.nextMarks.slice(0,4),['lethal','aggravated','','bashing'])
  console.log(mode,'V20 totals and wounds matched Go')
  const red=await page.evaluate(async()=>JSON.parse(await window.dndSheet(JSON.stringify({
    version:1,system:'CYBERPUNK_RED',values:{health:{current:14},stats:{INT:6,BODY:6,WILL:6,REF:8},
    roles:[{key:'solo',rank:4,choices:{threatDetection:2,initiative:1}}]},
    red:{facts:{},skills:{perception:'INT'}}}))).red)
  assert.deepEqual([red.maximum,red.penalty,red.bases.perception,red.initiative],[40,2,6,9])
  console.log(mode,'RED modifiers matched the server')
  console.log(mode,'Go worker matched '+data.length+' server vectors')
}

// Run on loopback without a service worker so every fault reaches the real Go worker.
export async function sheetRecoverySmoke(page,url) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  let stalled
  let attempts=0
  let workers=0
  page.on('worker',worker=>{if(worker.url()===url+'sheet-worker.js')workers++})
  await page.context().route(url+'sheet.wasm',route=>{
    attempts++
    if(attempts===1)return route.fulfill({status:503,body:'temporarily unavailable'})
    if(attempts===2)return route.fulfill({contentType:'application/wasm',body:'incomplete'})
    if(attempts===3){stalled=route;return}
    return route.continue()
  })
  const input=JSON.parse(fs.readFileSync(new URL('../../internal/sheetrules/testdata/profile.json',import.meta.url)))
  const batch=rows=>page.evaluate(async values=>{
    let timer
    try {
      return await Promise.race([
        Promise.all(values.map(async value=>JSON.parse(await window.dndSheet(JSON.stringify(value))))),
        new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error('Unresolved sheet requests')),30000)}),
      ])
    } finally {clearTimeout(timer)}
  },rows)
  for(const failure of ['503','truncated binary']) {
    const replies=await batch([input,input,input])
    assert.deepEqual(replies,Array(3).fill({error:'unavailable'}),failure)
  }
  assert.equal(attempts,2)
  const before=performance.now()
  try {
    const replies=await batch([input,input])
    assert.deepEqual(replies,Array(2).fill({error:'unavailable'}))
    assert.ok(performance.now()-before>=19000,'stalled worker did not wait for the real watchdog')
    assert.ok(stalled)
  } finally {await stalled?.abort()}
  const [ok,future,previous,again]=await batch([input,{...input,version:2},{...input,version:0},input])
  assert.equal(ok.metrics.defense.total,18)
  assert.deepEqual(future,{error:'invalid_input'})
  assert.deepEqual(previous,{error:'invalid_input'})
  assert.deepEqual(again,ok)
  await sheetEngineSmoke(page,'Recovered')
  assert.equal(attempts,4)
  assert.equal(workers,4)
  await page.reload()
  await page.waitForFunction(()=>typeof window.dndSheet==='function')
  assert.deepEqual(await batch([input]),[ok])
  assert.equal(workers,5)
  assert.equal(attempts,5)
  console.log('Engine recovered from failed, corrupt and stalled downloads, rejected incompatible inputs and restarted')
}
