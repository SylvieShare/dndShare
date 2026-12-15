import fs from 'node:fs'
import assert from 'node:assert/strict'

// Reboot the worker after the offline reload and run the very same vectors as Go.
export async function sheetEngineSmoke(page) {
  const cases=JSON.parse(fs.readFileSync(new URL('../../internal/sheetrules/testdata/casting.json',import.meta.url)))
  const data=await page.evaluate(async rows=>Promise.all(rows.map(async ({values,effects,entry})=>{
    const response=await window.dndSheet(JSON.stringify({version:1,values,effects,entries:{spell:entry}}))
    return JSON.parse(response)
  })),cases)
  for(const [index,result] of data.entries()){
    const {modifier,attack,calculated,save}=result.spells.spell
    assert.equal(result.version,1)
    assert.deepEqual([modifier,attack,calculated,save],cases[index].expected,cases[index].label)
  }
  console.log('Offline Go worker matched '+data.length+' server vectors')
}
