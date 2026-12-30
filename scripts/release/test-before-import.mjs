// Run only on a local staged release, with a synthetic API and a fresh browser profile.
import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
import {mkdtempSync} from 'node:fs'
import http from 'node:http'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import {fixtureApi} from '../../compose/scripts/fixture-api.mjs'
import {browserHost} from './browser-host.mjs'
import {beforeVueImport,recoverPriorMap} from './switch-before-import.mjs'
import {recoverVueEdit} from './switch-prior.mjs'

const root=fileURLToPath(new URL('../../',import.meta.url))
const [directory,...engines]=process.argv.slice(2)
assert.ok(directory && engines.length && engines.every(name=>['chromium','firefox','webkit'].includes(name)))
const stage=path.resolve(directory)
assert.equal(path.basename(path.dirname(stage)),'web-switch')
assert.ok(path.basename(stage).startsWith('run-'))
const playwright=createRequire(path.join(root,'compose/scripts/package.json'))('playwright')
const host=await browserHost(root,stage,900)
let api,mode
const select=value=>{mode=value}
const server=http.createServer((req,res)=>{
  if(req.url.startsWith('/api/'))return api.handle(req,res)
  host.serve(req,res,mode,'dndshare.ru')
})
try {
  await new Promise((resolve,reject)=>server.once('error',reject).listen(0,'127.0.0.1',resolve))
  const origin='http://localhost:'+server.address().port
  for(const name of engines){
    const browser=await playwright[name].launch(name==='chromium'?{executablePath:process.env.DND_TEST_CHROMIUM||undefined}:{})
    try {
      for(const lost of [false,true]){
        let identity
        api=fixtureApi(true,{configure:data=>{identity=data.user}})
        const output=mkdtempSync(path.join(stage,'before-import-'+name+'-'))
        console.log(name,browser.version(),output)
        await recoverVueEdit(browser,origin,output,api.requests,select,lost,{
          beforeImport:beforeVueImport(origin,output,identity,api.requests,select),
        })
        api=fixtureApi(true,{configure:data=>{identity=data.user}})
        await recoverPriorMap(browser,origin,output,identity,api.requests,select,lost)
      }
    } finally {await browser.close()}
  }
} finally {
  server.closeAllConnections()
  server.close()
  await host.close()
}
