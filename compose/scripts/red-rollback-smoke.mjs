import assert from 'node:assert/strict'
import fs from 'node:fs'
import {fixtureServer} from './fixture-server.mjs'
import {chromium} from 'playwright'
import {fixtureApi} from './fixture-api.mjs'
import {openWizardResultInVue} from './wizard-result-vue.mjs'
import {redFixture} from './red-fixture.mjs'

// Requires the documents emitted by SystemContractsTest and a local Vue release.
const read=path=>JSON.parse(fs.readFileSync(new URL('../'+path,import.meta.url)))
const roles=read('shared/content/rules/red.json').templates
const redCatalogue=redFixture()
assert.equal(new Set(roles.map(role=>role.key)).size,10)
const api=fixtureApi(true)
const returning=process.argv.includes('--wizard-return')
const server=fixtureServer(api)
const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM || undefined})
try {
  await new Promise((resolve,reject)=>server.once('error',reject).listen(0,'127.0.0.1',resolve))
  const url='http://127.0.0.1:'+server.address().port+'/'
  const transport=await browser.newPage()
  for(const role of roles)for(const method of ['streetrat','edgerunner','complete']){
    const caseId='red-'+role.key+'-'+method
    const data=read('rules/build/test-red/character-'+role.key+'-'+method+'.json')
    assert.equal(data.values.roles[0].key,role.key)
    assert.equal(data.values.creation.method,method)
    assert.equal(data.values.creation.complete,true)
    const result=await transport.request.post(url+'api/chars',{data:{templateId:3,sourceVersionId:4,data}})
    assert.ok(result.ok())
    const {uuid}=await result.json()
    const original=await (await transport.request.get(url+'api/char/'+uuid)).json()
    assert.deepEqual(original.data,data)
    const context=returning?await browser.newContext({viewport:{width:390,height:915},locale:'ru-RU'}):null
    const page=context?await context.newPage():transport
    try {
      if(returning){
        await page.route(url+'api/cyberpunk-red/catalogue',route=>route.fulfill({json:{items:redCatalogue}}))
        await page.goto(url+'#/char/'+uuid)
        await page.waitForSelector('canvas')
      }
      await openWizardResultInVue(page,url,uuid,original,{kind:'red',redCatalogue,roleTitle:role.name,caseId})
    } finally {await context?.close()}
  }
  assert.equal(api.requests.filter(r=>r==='POST /chars').length,30)
} finally {
  await browser.close()
  server.closeAllConnections()
  server.close()
}
