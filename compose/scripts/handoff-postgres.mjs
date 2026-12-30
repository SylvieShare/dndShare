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
import {priorCommand} from './prior-command-postgres.mjs'
import {recoverVueEdit} from '../../scripts/release/switch-prior.mjs'

const [api,hero,scenario]=process.argv.slice(2)
assert.match(api,/^http:\/\/127\.0\.0\.1:\d+$/)
assert.match(hero,/^[0-9a-f-]{36}$/)
assert.ok(['edit','receipt','later','command','command-receipt'].includes(scenario))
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
  async function afterCommit(context,origin,before){
    const gm=await browser.newContext()
    try {
      const base=origin+'/api'
      await json(await gm.request.post(base+'/user/auth',
        {data:{login:'release-guest',password:'local-guest-pass'}}))
      const {uuid}=await json(await gm.request.post(base+'/sessions',
        {data:{name:'Маяк',systemId:1,sourceVersionId:1}}))
      const {chars}=await json(await context.request.get(base+'/chars'))
      const charId=chars.find(item=>item.uuid===hero).id
      const join=await context.request.post(base+'/sessions/'+uuid+'/join',{data:{charId,replaceExisting:false}})
      assert.equal(join.status(),204)
      const endpoint=base+'/char/'+hero
      const edit=await json(await gm.request.patch(endpoint+'/data',{data:{
        baseVersion:before.version,mutationId:'f35cf5f6-1c4d-40c3-8cee-c3ef3f4dc7b6',
        patches:[{op:'set',path:['values','person_origin'],value:'Проводник'}],metadata:[{}],
      }}))
      assert.equal(edit.version,before.version+1)
      const changed=await json(await context.request.get(endpoint))
      assert.equal(changed.data.values.person_origin,'Проводник')
      assert.equal(changed.data.values.notes,before.data.values.notes)
      return changed
    } finally {await gm.close()}
  }
  if(scenario.startsWith('command')){
    await priorCommand(browser,origin,hero,output,requests,client=>{mode=client},scenario==='command-receipt')
  }else await recoverVueEdit(browser,origin,output,requests,client=>{mode=client},scenario!=='edit',
    {hero,authenticate,afterCommit:scenario==='later'?afterCommit:null})
} catch(e) {
  console.error(requests.slice(-18))
  throw e
} finally {
  await browser?.close()
  server.closeAllConnections()
  server.close()
  await host.close()
}
