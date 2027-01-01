import assert from 'node:assert/strict'
import fs from 'node:fs'
import {chromium,firefox,webkit} from 'playwright'
import {waitForCanvasLabel,waitForPrimaryAction} from './canvas-actions.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {fixtureServer} from './fixture-server.mjs'
import {wizardRecord} from './wizard-choices-smoke.mjs'
import {visible,dropWizardImage,portrait,icon} from './wizard-media-smoke.mjs'
import {identity,fillV20,v20Key} from './v20-review.mjs'
import {creationResponse,createsCharacter} from './wizard-requests.mjs'

const engine=process.env.DND_TEST_ENGINE||'chromium'
const browser=await ({chromium,firefox,webkit})[engine].launch(engine==='chromium'?{executablePath:process.env.DND_TEST_CHROMIUM||undefined}:{})
const api=fixtureApi(true)
const server=fixtureServer(api)
const page=await browser.newPage({locale:'ru-RU',viewport:{width:390,height:915}})
const errors=[]
page.on('pageerror',e=>errors.push(e.message))
const output=fs.mkdtempSync('build/v20-'+engine+'-')
console.log(output)
const shot=label=>page.screenshot({path:output+'/'+label+'.png'})
const tap=async(p,x,y)=>{await p.mouse.click(x,y,{delay:40});await p.waitForTimeout(300)}
const ready=async()=>{
  await page.waitForSelector('canvas')
  await waitForCanvasLabel(page,{x:52,y:5,width:218,height:62},48)
  await page.waitForTimeout(550)
}
const writes=()=>api.requests.filter(createsCharacter)
async function sheetMedia(label){
  await visible(page,label+' icon',[icon],{x:0,y:0,width:150,height:72})
  await visible(page,label+' portrait',[portrait],{x:0,y:155,width:180,height:285})
}
try{
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
  const url='http://127.0.0.1:'+server.address().port+'/'
  const wizard=url+'#/chars/new/vtm-v20'
  await page.goto(wizard)
  await ready()
  await tap(page,215,880)
  assert.equal(page.url(),wizard)
  await fillV20(page,tap)
  await page.setViewportSize({width:390,height:915})
  await page.reload()
  await ready()
  await waitForPrimaryAction(page,329,880)
  const face=await dropWizardImage(page,url,230,709,portrait)
  const badge=await dropWizardImage(page,url,344,675,icon)
  assert.notEqual(face.upload_id,badge.upload_id)
  const draft=await wizardRecord(page,v20Key)
  assert.equal(draft.portraitUpload.upload_id,face.upload_id)
  assert.equal(draft.iconUploadId,badge.upload_id)
  assert.deepEqual({char_name:draft.name,...draft.persona},identity)
  await page.reload()
  await ready()
  await waitForPrimaryAction(page,329,880)
  await visible(page,'restored',[portrait,icon])
  await shot('restored')
  await tap(page,210,880)
  await page.waitForURL(url+'#/chars/preview',{timeout:6000})
  await ready()
  await shot('preview')
  await sheetMedia('preview')
  await page.reload()
  await page.waitForURL(wizard,{timeout:15000})
  await ready()
  await waitForPrimaryAction(page,329,880)
  assert.deepEqual(await wizardRecord(page,v20Key),draft)
  assert.equal(writes().length,0)
  const sent=page.waitForResponse(creationResponse,{timeout:10000})
  await tap(page,329,880)
  const response=await sent
  assert.ok(response.ok())
  const packet=response.request().postDataJSON()
  assert.equal(packet.templateId,2)
  assert.equal(packet.sourceVersionId,3)
  assert.equal(packet.iconImageUploadId,badge.upload_id)
  const {ava,...fields}=packet.data.values
  assert.deepEqual(fields,identity)
  assert.equal(ava.upload_id,face.upload_id)
  const {uuid}=await response.json()
  await page.waitForURL(url+'#/char/'+uuid,{timeout:8000})
  await page.reload()
  await ready()
  await shot('saved')
  await sheetMedia('saved')
  const saved=await (await page.request.get(url+'api/char/'+uuid)).json()
  assert.equal(saved.iconImageId,badge.upload_id)
  assert.deepEqual(saved.data,packet.data)
  assert.equal(await wizardRecord(page,v20Key),null)
  assert.equal(writes().length,1)
  assert.deepEqual(errors,[])
  console.log('Verified V20 preview, media, reload and creation',uuid)
}catch(error){
  await shot('failed')
  throw error
}finally{
  await browser.close()
  server.closeAllConnections()
  server.close()
}
