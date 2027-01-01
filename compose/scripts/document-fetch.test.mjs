import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'
import {test} from 'node:test'
import assert from 'node:assert/strict'

const source=readFileSync(new URL('../shared/webpack/document-fetch.cjs',import.meta.url),'utf8')
function documentFetch(request,signals=AbortSignal){
  const events=new EventTarget()
  let timer
  const scope={module:{},fetch:request,Blob,AbortController,AbortSignal:signals,
    setTimeout:fn=>{timer=fn;return 1},clearTimeout:()=>{timer=undefined},
    addEventListener:events.addEventListener.bind(events)}
  runInNewContext(source,scope)
  assert.equal(scope.fetch,request)
  return {...scope.module.exports,scope,
    navigate:()=>events.dispatchEvent(new Event('beforeunload')),
    show:()=>events.dispatchEvent(new Event('pageshow')),
    timeout:()=>timer?.(),
    hide:persisted=>events.dispatchEvent(Object.assign(new Event('pagehide'),{persisted}))}
}

test('resource requests use the original document across navigation and cache restoration',async()=>{
  const calls=[]
  const {scope,hide,read}=documentFetch((url,options)=>{calls.push({url,options});return 'original'})
  scope.fetch=()=>assert.fail('wrong window')
  hide(true)
  assert.equal(await read('icon',{cache:'no-store'}),'original')
  assert.equal(calls[0].options.cache,'no-store')
  assert.equal(calls[0].options.signal.aborted,false)
  hide(false)
  assert.equal(calls[0].options.signal.aborted,true)
  await assert.rejects(read('late'),{name:'AbortError'})
  assert.equal(calls.length,1)
})

test('cancelling one icon leaves siblings active until the document closes',async()=>{
  const {read,hide}=documentFetch((_,options)=>options.signal)
  const parent=new AbortController()
  const first=await read('one',{signal:parent.signal})
  const second=await read('two',{signal:new AbortController().signal})
  parent.abort()
  assert.equal(first.aborted,true)
  assert.equal(second.aborted,false)
  hide(false)
  assert.equal(second.aborted,true)
})

test('older engines retain caller cancellation and live errors propagate',async()=>{
  const {read}=documentFetch((path,options)=>{
    if(path==='broken')throw Error('network failure')
    return options.signal
  },{})
  const signal=new AbortController().signal
  assert.equal(await read('ok',{signal}),signal)
  await assert.rejects(read('broken'),/network failure/)
})

test('cancelled navigation resumes only once and keeps caller cancellation',async()=>{
  const calls=[]
  const {read,navigate,timeout}=documentFetch((url,options)=>{calls.push(url);return options.signal})
  navigate()
  navigate()
  const controller=new AbortController()
  const pending=read('font',{signal:controller.signal})
  assert.deepEqual(calls,[])
  timeout()
  const signal=await pending
  assert.deepEqual(calls,['font'])
  controller.abort()
  assert.equal(signal.aborted,true)
})

test('restoring the page resumes its request with the original options',async()=>{
  const calls=[]
  const {network,navigate,hide,show}=documentFetch((url,options)=>{calls.push(url);return options})
  navigate()
  const options={method:'GET',credentials:'same-origin',signal:new AbortController().signal}
  const pending=network('/api/user/checkAuth',options)
  hide(true)
  assert.deepEqual(calls,[])
  show()
  assert.equal(await pending,options)
  assert.deepEqual(calls,['/api/user/checkAuth'])
})

test('closing does not abort submitted writes or start late requests',async()=>{
  const calls=[]
  const {network,read,navigate,hide}=documentFetch((url,options)=>{calls.push(url);return options})
  const options={method:'PATCH',body:'{}',signal:new AbortController().signal}
  assert.equal(await network('started',options),options)
  navigate()
  const late=network('late',options)
  const font=read('font')
  hide(false)
  await assert.rejects(late,{name:'AbortError'})
  await assert.rejects(font,{name:'AbortError'})
  assert.deepEqual(calls,['started'])
  assert.equal(options.signal.aborted,false)
})

test('offline Compose artwork reads the response bytes without a temporary blob URL',async()=>{
  const data=new TextEncoder().encode('<vector/>')
  const response=new Response(data,{headers:{'content-type':'text/xml'}})
  Object.defineProperty(response,'url',{value:'http://localhost/static/ui/composeResources/tabs/person.xml'})
  response.blob=()=>assert.fail('native blob conversion can fail during WebKit reload')
  const {read}=documentFetch(()=>response)
  const resource=await read(response.url)
  assert.equal(resource.bodyUsed,false)
  const blob=await resource.blob()
  assert.ok(blob instanceof Blob)
  assert.equal(blob.type,'text/xml')
  assert.equal(blob.size,data.length)
  assert.equal(response.bodyUsed,true)
  const bytes=new Uint8Array(await blob.arrayBuffer())
  assert.deepEqual(bytes,data)
  bytes.fill(0)
  assert.deepEqual(new Uint8Array(await blob.arrayBuffer()),data)
  await assert.rejects(resource.blob(),TypeError)
})

test('asset handling preserves HTTP errors and leaves API responses untouched',async()=>{
  for(const [path,status] of [['/api/user/checkAuth',200],['/composeResources/missing.xml',404]]){
    const response=new Response('body',{status})
    Object.defineProperty(response,'url',{value:'http://localhost'+path})
    const original=response.blob
    const {network,read}=documentFetch(()=>response)
    assert.equal((await read(path)).blob,original)
    assert.equal((await network(path)).blob,original)
    assert.equal(response.bodyUsed,false)
  }
})
