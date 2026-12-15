import fs from 'node:fs'
import assert from 'node:assert/strict'

// Reboot the worker after the offline reload and run the very same vectors as Go.
export async function sheetEngineSmoke(page) {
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
  assert.equal(metrics.initiative,8)
  assert.equal(metrics.maximum,34)
  assert.equal(spells.spark.save,16)
  console.log('Offline sheet, skills, saves, HP, armor and movement matched server')
  const input=JSON.parse(fs.readFileSync(new URL('../../internal/sheetrules/testdata/advance.json',import.meta.url)))
  const {advance}=await page.evaluate(async data=>JSON.parse(await window.dndSheet(JSON.stringify(data))),input)
  assert.equal(advance.classes['11'].level,6)
  assert.equal(advance.classes['11'].improvement,true)
  assert.deepEqual(advance.classes['12'].missing,[['STR'],['CHA']])
  assert.equal(advance.health['10'][0],4)
  assert.equal(advance.health['10'][1],1)
  console.log('Offline multiclass and level health matched Go')
  const night=JSON.parse(fs.readFileSync(new URL('../../internal/sheetrules/testdata/vampire.json',import.meta.url)))
  const {vampire}=await page.evaluate(async input=>JSON.parse(await window.dndSheet(JSON.stringify(input))),night)
  assert.equal(vampire.available,114)
  assert.equal(vampire.current,5)
  assert.equal(vampire.lastWound,4)
  assert.deepEqual(vampire.nextMarks.slice(0,4),['lethal','aggravated','','bashing'])
  console.log('Offline V20 totals and wounds matched Go')
  const red=await page.evaluate(async()=>JSON.parse(await window.dndSheet(JSON.stringify({
    version:1,system:'CYBERPUNK_RED',values:{health:{current:14},stats:{INT:6,BODY:6,WILL:6,REF:8},
    roles:[{key:'solo',rank:4,choices:{threatDetection:2,initiative:1}}]},
    red:{facts:{},skills:{perception:'INT'}}}))).red)
  assert.deepEqual([red.maximum,red.penalty,red.bases.perception,red.initiative],[40,2,6,9])
  console.log('Offline RED modifiers matched the server')
  console.log('Offline Go worker matched '+data.length+' server vectors')
}
