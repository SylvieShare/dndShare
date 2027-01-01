import assert from 'node:assert/strict'
import {chromium} from 'playwright'
import {fixtureApi} from './fixture-api.mjs'
import {fixtureServer} from './fixture-server.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'
import {createsCharacter} from './wizard-requests.mjs'
import {wizardArtwork} from './wizard-media-smoke.mjs'
import {identity} from './v20-review.mjs'

let heroes
const api=fixtureApi(true,{configure(data){heroes=data.heroes}})
const before=new Set(heroes.keys())
const server=fixtureServer(api)
const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM||undefined})
let media
try{
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
  media=await wizardArtwork(await browser.newPage(),'http://127.0.0.1:'+server.address().port+'/')
}finally{
  await browser.close()
  server.closeAllConnections()
  server.close()
}
const {char_name:name,...persona}=identity
const draft={template:'VTM20',version:'V20',editionId:3,name,persona,portraitUpload:media.portrait,iconUploadId:media.icon.upload_id}
const seed=Buffer.from(JSON.stringify(draft)).toString('base64')
await sheetFixture(api,'v20-create','v20-create','V20CreationTest',['-e','seed',seed])
const created=[...heroes.values()].filter(hero=>!before.has(hero.uuid))
assert.equal(created.length,1)
assert.equal(api.requests.filter(createsCharacter).length,1)
const [sheet]=created
assert.equal(sheet.templateName,'VTM20')
assert.equal(sheet.sourceVersionId,3)
assert.equal(sheet.iconImageId,draft.iconUploadId)
const {ava,...values}=sheet.data.values
assert.equal(ava.upload_id,media.portrait.upload_id)
assert.deepEqual(values,identity)
console.log('Android V20 verified eight fields, portrait, icon, preview, recreation and one save')
