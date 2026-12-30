import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

// The instrumented activity observes the committed edit via GET, then
// recreates itself. Hold the PATCH reply until the new activity checks auth.
let observed=false
const api=fixtureApi(true,{beforeSheetReceipt:async key=>{
  if(key!=='hero')return
  const start=api.requests.length
  for(let n=0;n<150;n++){
    if(api.requests.slice(start).includes('GET /user/checkAuth')){
      observed=true
      break
    }
    await new Promise(resolve=>setTimeout(resolve,100))
  }
}})
await sheetFixture(api,'delivery','rich-keyboard','RichKeyboardTest#formattingUsesTheSelectedRangeAfterTouch')
assert.ok(observed,'Activity must restart while PATCH is pending')
assert.equal(api.requests.filter(r=>r==='PATCH /char/hero/data').length,1)
console.log('Android activity recreated before acknowledgement, one PATCH and one history entry')
