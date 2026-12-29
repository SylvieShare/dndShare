// Exercise a single migration scenario against the artifacts of an isolated web-switch rehearsal.
import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {createRequire} from 'node:module'
import {once} from 'node:events'
import http from 'node:http'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import {fixtureApi} from '../../compose/scripts/fixture-api.mjs'
import {browserHost} from './browser-host.mjs'
import {recoverVueEdit} from './switch-prior.mjs'
import {recoverVueWizards} from './switch-wizards.mjs'

const root=fileURLToPath(new URL('../../',import.meta.url))
const engines=createRequire(path.join(root,'compose/scripts/package.json'))('playwright')
const dir=path.resolve(process.argv[2])
const name=process.argv[3]||'chromium'
assert.ok(['chromium','firefox','webkit'].includes(name))
assert.equal(path.dirname(dir),path.join(root,'build','web-switch'))
const scenario=process.argv[4]||'wizard'
assert.ok(['wizard','edit','receipt'].includes(scenario))
const output=path.join(dir,scenario+'-'+name)
mkdirSync(output,{recursive:true})
const host=await browserHost(root,dir)
const api=fixtureApi(true)
let mode='split',browser
const server=http.createServer((req,res)=>{
  if(req.url.startsWith('/api/'))return api.handle(req,res)
  host.serve(req,res,mode,'dndshare.ru')
})
try {
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  browser=await engines[name].launch({headless:true,
    executablePath:name==='chromium'?process.env.DND_TEST_CHROMIUM||undefined:undefined})
  console.log(name,browser.version())
  const origin='http://localhost:'+server.address().port
  const select=client=>{mode=client}
  if(scenario==='wizard')await recoverVueWizards(browser,origin,output,api.requests,select)
  else await recoverVueEdit(browser,origin,output,api.requests,select,scenario==='receipt')
} finally {
  await browser?.close()
  server.closeAllConnections()
  server.close()
  await host.close()
}
