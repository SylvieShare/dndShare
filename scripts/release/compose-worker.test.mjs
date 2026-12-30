import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {test} from 'node:test'
import {runInNewContext} from 'node:vm'
import {routeSamples,composeSamples} from '../../compose/parity/route-samples.mjs'

const script=readFileSync(new URL('./compose-worker.js',import.meta.url),'utf8')
function harness({existing=false,changed=false,full=false}={}){
  const handlers={}
  const bundle='static/compose-current'
  const name='dndshare-shell-'+bundle
  const stores=new Map([['dndshare-shell-previous',new Map()],['another-app',new Map()]])
  if(existing)stores.set(name,new Map([['/index.html','known-good']]))
  const assets=['/'+bundle+'/start.js','/'+bundle+'/sheet.wasm']
  const shell='<script src="/'+bundle+'/start.js"></script>'
  let offline=false,claimed=false
  const caches={
    has:key=>stores.has(key),delete:key=>stores.delete(key),keys:()=>[...stores.keys()],
    async match(req,{cacheName}){
      return stores.get(cacheName)?.get(typeof req==='string'?req:new URL(req.url).pathname)
    },
    async open(key){
      if(!stores.has(key))stores.set(key,new Map())
      const rows=stores.get(key)
      return {
        addAll(paths){for(const path of paths)rows.set(path,'static')},
        put:async(path,response)=>{if(full)throw Error('quota');rows.set(path,await response.text())},
        match:req=>rows.get(typeof req==='string'?req:new URL(req.url).pathname)
      }
    }
  }
  const location=new URL('https://new.dndshare.ru')
  const self={assets,bundle,clients:{claim(){claimed=true}},addEventListener(key,fn){handlers[key]=fn}}
  const fetch=async(req,options)=>{
    if(offline)throw Error('offline')
    if(req==='/index.html'){
      assert.equal(options.cache,'no-store')
      return new Response(changed?'different release':shell)
    }
    return 'network'
  }
  runInNewContext(script,{self,caches,fetch,location,URL,Response})
  function lifecycle(key){
    let task
    handlers[key]({waitUntil(value){task=value}})
    return task
  }
  function request(path,method='GET',headers={}){
    let reply
    handlers.fetch({request:{url:new URL(path,location).href,method,mode:'navigate',headers:new Headers(headers)},
      respondWith(value){reply=value}})
    return reply
  }
  return {stores,name,lifecycle,request,shell,claimed:()=>claimed,disconnect(){offline=true}}
}

test('interrupted installation leaves the current release and unrelated storage intact',async()=>{
  for(const options of [{changed:true},{full:true},{existing:true,changed:true}]){
    const env=harness(options)
    await assert.rejects(env.lifecycle('install'),options.full?/quota/:/Release changed/)
    assert.equal(env.stores.has(env.name),!!options.existing)
    if(options.existing)assert.equal(env.stores.get(env.name).get('/index.html'),'known-good')
    assert.ok(env.stores.has('dndshare-shell-previous')&&env.stores.has('another-app'))
    assert.equal(env.claimed(),false)
  }
})
test('only versioned assets and offline navigations use shell storage',async()=>{
  const env=harness()
  await env.lifecycle('install')
  assert.ok(env.stores.has('dndshare-shell-previous'))
  await env.lifecycle('activate')
  assert.equal(env.claimed(),true)
  assert.ok(!env.stores.has('dndshare-shell-previous')&&env.stores.has('another-app'))
  assert.equal(await env.request('/char/a?tab=magic'),'network')
  env.disconnect()
  for(const path of [...routeSamples,...composeSamples,'/char/a?tab=magic','/map-screen/7','/sessions/s','/handbook/objects?q=x'])
    assert.equal(await env.request(path),env.shell)
  assert.equal(await env.request('/static/compose-current/start.js'),'static')
  for(const path of ['/api/char/a','/api/health','/legacy.html','/compose.html','/handbook-other','/static/compose-current/start.js?query','/other','https://other.invalid/char/a'])
    assert.equal(env.request(path),undefined)
  assert.equal(env.request('/char/a','POST'),undefined)
  assert.equal(env.request('/static/compose-current/sheet.wasm','GET',{Range:'bytes=0-8'}),undefined)
})

test('waiting releases serve only their exact, fully staged assets to an older controller',async()=>{
  const env=harness()
  await env.lifecycle('install')
  await env.lifecycle('activate')
  const bundle='static/compose-0123456789abcdef01234567'
  const asset='/'+bundle+'/sheet.wasm'
  const name='dndshare-shell-'+bundle
  const files=new Map([[asset,'new wasm']])
  env.stores.get('another-app').set(asset,'wrong cache')
  const count=env.stores.size
  assert.equal(await env.request(asset),'network')
  assert.equal(env.stores.size,count)
  env.stores.set(name,files)
  assert.equal(await env.request(asset),'network')
  files.set('/index.html','installed')
  assert.equal(await env.request(asset),'new wasm')
  for(const path of [asset+'?v=1','https://other.invalid'+asset,'/static/compose-not-a-version/sheet.wasm'])
    assert.equal(env.request(path),undefined)
  assert.equal(env.request(asset,'POST'),undefined)
  assert.equal(env.request(asset,'GET',{Range:'bytes=0-1'}),undefined)
  env.disconnect()
  assert.equal(await env.request(asset),'new wasm')
  assert.equal(await env.request('/static/compose-current/sheet.wasm'),'static')
  assert.equal(await env.request('/char/demo'),env.shell)
  await assert.rejects(env.request('/'+bundle+'/unknown.js'),/offline/)
  env.stores.delete(name)
  await assert.rejects(env.request(asset),/offline/)
})
