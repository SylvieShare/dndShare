// Only the app API belongs to this isolated PostgreSQL fixture. Serve both web
// clients through the release router on a single loopback origin, sharing cookies and IDB.
import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {once} from 'node:events'
import http from 'node:http'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import {databaseBrowser,json} from './postgres-session.mjs'
import {browserHost} from '../../scripts/release/browser-host.mjs'
import {recoverVueEdit} from '../../scripts/release/switch-prior.mjs'

const [api,hero,scenario]=process.argv.slice(2)
assert.match(api,/^http:\/\/127\.0\.0\.1:\d+$/)
assert.match(hero,/^[0-9a-f-]{36}$/)
assert.ok(['edit','receipt'].includes(scenario))
const output=path.join(process.env.DND_COMPOSE_OUTPUT,'handoff-'+scenario)
mkdirSync(output,{recursive:true})
const root=fileURLToPath(new URL('../..',import.meta.url))
const host=await browserHost(root,path.dirname(process.env.DND_COMPOSE_RELEASE))
const requests=[]
let mode='split',browser
const server=http.createServer((req,res)=>{
  if(!req.url.startsWith('/api/'))return host.serve(req,res,mode,'dndshare.ru')
  requests.push(req.method+' '+req.url.split('?')[0].slice(4))
  const upstream=http.request(api+req.url,{method:req.method,headers:req.headers},reply=>{
    res.writeHead(reply.statusCode,reply.headers)
    reply.pipe(res)
  })
  upstream.on('error',()=>{if(!res.headersSent)res.writeHead(502);res.end()})
  res.once('close',()=>upstream.destroy())
  req.pipe(upstream)
})
try {
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  browser=(await databaseBrowser(api,'handoff-'+scenario)).browser
  async function authenticate(context){
    const auth=await json(await context.request.post(origin+'/api/user/auth',
      {data:{login:'release-owner',password:'local-owner-pass'}}))
    assert.ok(auth.auth)
    const profile=await json(await context.request.get(origin+'/api/user/checkAuth'))
    const guide=await context.request.put(origin+'/api/account/tutorials',{data:{
      flowId:'character',sourceKey:'edition:1',device:'desktop',revision:59,status:'completed'}})
    assert.equal(guide.status(),204)
    return profile.user.id
  }
  await recoverVueEdit(browser,origin,output,requests,client=>{mode=client},scenario==='receipt',{hero,authenticate})
} catch(e) {
  console.error(requests.slice(-18))
  throw e
} finally {
  await browser?.close()
  server.closeAllConnections()
  server.close()
  await host.close()
}
