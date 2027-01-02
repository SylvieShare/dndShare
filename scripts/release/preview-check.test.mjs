import {test} from 'node:test'
import assert from 'node:assert/strict'
import {publicRequest,inspectShell,verifyPublicRouting} from './preview-check.mjs'

test('guest checks cannot write or follow unrelated origins',()=>{
  const domain='https://new.dndshare.ru'
  assert.equal(publicRequest('GET',domain+'/rules'),true)
  for(const method of ['POST','PATCH','DELETE','PUT'])assert.equal(publicRequest(method,domain+'/api'),false)
  for(const url of ['http://new.dndshare.ru','https://new.dndshare.ru.invalid','https://a@new.dndshare.ru',
    'https://storage.yandexcloud.net/private','https://storage.yandexcloud.net/dndshare/system-item-media/v1/a?token=x'])
    assert.equal(publicRequest('GET',url),false)
  assert.equal(publicRequest('GET','https://storage.yandexcloud.net/dndshare/system-item-media/v1/a.webp'),true)
})

test('offline shell requires this version and excludes API data',()=>{
  const bundle='static/compose-'+'0'.repeat(24)
  const paths=['/index.html','/'+bundle+'/sheet.wasm','/'+bundle+'/start.js']
  assert.equal(inspectShell(paths,bundle),3)
  for(const extra of ['/api/char/abc','/static/other/main.js'])assert.throws(()=>inspectShell([...paths,extra],bundle))
  for(const missing of paths)assert.throws(()=>inspectShell(paths.filter(p=>p!==missing),bundle))
})

test('checks exact public entries and rejects a different release or client on any host',async()=>{
  const site={
    sha:'1'.repeat(40),bundle:'static/compose-'+'2'.repeat(24),
    vue:Buffer.from('Vue'),compose:Buffer.from('Compose'),
    worker:Buffer.from('self.bundle='),start:Buffer.from('start'),
  }
  function publicFiles({staleHost,wrongClient}={}){
    return async (address,options)=>{
      assert.equal(options.redirect,'error')
      const url=new URL(address)
      const preview=url.hostname==='new.dndshare.ru'
      if(url.pathname==='/api/health')return Response.json({
        status:'ok',commitSha:url.hostname===staleHost?'3'.repeat(40):site.sha,
      })
      if(url.pathname==='/handbook')return new Response(preview||url.hostname===wrongClient?site.compose:site.vue)
      if(url.pathname==='/dnd-worker.js')return new Response(preview?site.worker:'self.registration.unregister()')
      assert.equal(url.pathname,'/'+site.bundle+'/start.js')
      assert.equal(preview,true)
      return new Response(site.start)
    }
  }
  const verified=await verifyPublicRouting(site,publicFiles())
  assert.deepEqual(verified.map(({host,client})=>[host,client]),[
    ['dndshare.ru','Vue'],['www.dndshare.ru','Vue'],['new.dndshare.ru','Compose'],['legacy.dndshare.ru','Vue'],
  ])
  await assert.rejects(verifyPublicRouting(site,publicFiles({staleHost:'www.dndshare.ru'})),/www[.]dndshare[.]ru/)
  await assert.rejects(verifyPublicRouting(site,publicFiles({wrongClient:'legacy.dndshare.ru'})),/entry differs/)
})
