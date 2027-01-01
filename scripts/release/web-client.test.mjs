import assert from 'node:assert/strict'
import {test} from 'node:test'
import {runInNewContext} from 'node:vm'
import fs from 'node:fs'
import {createHash} from 'node:crypto'
import {brotliDecompressSync,gunzipSync} from 'node:zlib'
import path from 'node:path'
import os from 'node:os'
import {stageWebClient, stageComposeBundle, webClient} from './web-client.mjs'

const html = '<script type="module" crossorigin src="/static/index-aa.js"></script>' +
  '<link rel="stylesheet" crossorigin href="/static/style-bb.css"><div id="app"></div>'
const wasm = Buffer.from([0,97,115,109,1,0,0,0])
function fixture(t) {
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'dndshare-web-choice-'))
  t.after(() => fs.rmSync(temp, {recursive: true, force: true}))
  const assets = path.join(temp, 'embed')
  const compose = path.join(temp, 'wasm')
  fs.mkdirSync(path.join(assets, 'static'),{recursive:true})
  fs.writeFileSync(path.join(assets, 'index.html'), html)
  fs.writeFileSync(path.join(assets, 'static/index-aa.js'),'// Vue')
  fs.writeFileSync(path.join(assets, 'static/style-bb.css'),'/* Vue */')
  return {assets,compose}
}
function manifest(compose){
  const paths=fs.readdirSync(compose,{recursive:true}).map(name=>name.split(path.sep).join('/')).filter(name=>
    name!=='worker.js' && !name.endsWith('.map') && fs.statSync(path.join(compose,name)).isFile()).sort()
  const script='// offline'
  const hash=createHash('sha256').update(script)
  for(const name of paths)hash.update(name).update(fs.readFileSync(path.join(compose,name)))
  fs.writeFileSync(path.join(compose,'worker.js'),"self.version = '"+hash.digest('hex')+"'\nself.files = "+JSON.stringify(paths)+'\n'+script)
}
function prepare(compose) {
  const resource=path.join(compose,'composeResources/ru.dndshare.resources')
  fs.mkdirSync(path.join(resource,'files'),{recursive:true})
  fs.mkdirSync(path.join(resource,'drawable'),{recursive:true})
  fs.writeFileSync(path.join(resource,'drawable/brand_mark.webp'),'logo')
  for(const file of ['creation','red','rules-2014','rules-2024','rules-red','turn-2014','turn-2024'])
    fs.writeFileSync(path.join(resource,'files',file+'.json'),'{}')
  fs.mkdirSync(path.join(compose,'composeResources'),{recursive:true})
  fs.writeFileSync(path.join(compose,'composeResources/logo.webp'),'stub')
  fs.writeFileSync(path.join(compose,'dndshare.js'),'// a.wasm b.wasm')
  fs.writeFileSync(path.join(compose,'basis.js'),'// dndDecodeBasis basis_transcoder.js')
  fs.writeFileSync(path.join(compose,'basis_transcoder.js'),'// basis_transcoder.wasm')
  fs.writeFileSync(path.join(compose,'sheet-go.js'),'globalThis.Go = class {}')
  fs.writeFileSync(path.join(compose,'sheet-loader.js'),'// sheet-worker.js')
  fs.writeFileSync(path.join(compose,'sheet-worker.js'),'// sheet-go.js sheet.wasm')
  for (const file of ['sheet.wasm','a.wasm','b.wasm','basis_transcoder.wasm']) fs.writeFileSync(path.join(compose,file),wasm)
  for (const file of ['worker.js','register.js','index.html','dndshare.js.map']) fs.writeFileSync(path.join(compose,file),'not for the site root')
  manifest(compose)
}

test('Vue does not require the Android SDK or Compose artifacts and stays byte-identical', t => {
  const {assets,compose} = fixture(t)
  assert.deepEqual(stageWebClient({client:'vue\r\n',assets,compose}), {client:'vue'})
  assert.equal(fs.readFileSync(path.join(assets,'index.html'),'utf8'),html)
  assert.deepEqual(fs.readdirSync(path.join(assets,'static')),['index-aa.js','style-bb.css'])
  for (const name of ['', 'Vue', 'dev', 'vue\ncompose']) assert.throws(() => webClient(name))
})

test('incomplete or mismatched Compose input fails without replacing the entry', t => {
  const {assets,compose} = fixture(t)
  prepare(compose)
  const stage = () => stageWebClient({client:'split',assets,compose})
  fs.writeFileSync(path.join(compose,'a.wasm'),'not wasm')
  assert.throws(stage, /Invalid or unreferenced/)
  fs.writeFileSync(path.join(compose,'a.wasm'),Buffer.concat([wasm,Buffer.from([1,20])]))
  assert.throws(stage, /Invalid or unreferenced/)
  fs.writeFileSync(path.join(compose,'a.wasm'),wasm)
  fs.renameSync(path.join(compose,'a.wasm'),path.join(compose,'c.wasm'))
  assert.throws(stage, /Invalid or unreferenced/)
  fs.unlinkSync(path.join(compose,'c.wasm'))
  assert.throws(stage, /Incomplete/)
  assert.equal(fs.readFileSync(path.join(assets,'index.html'),'utf8'),html)
})

test('rehearsal keeps Vue assets, separates Wasm by content and separates the original HTML', t => {
  const input = fixture(t)
  prepare(input.compose)
  const first = stageWebClient({...input,client:'split'})
  const out = path.join(input.assets,first.prefix)
  assert.equal(fs.readFileSync(path.join(input.assets,'index.html'),'utf8'),html)
  const entry = fs.readFileSync(path.join(input.assets,'compose.html'),'utf8')
  assert.ok(entry.includes('/'+first.prefix+'/start.js'))
  assert.ok(!entry.includes('/static/index-aa.js'))
  assert.equal(fs.readFileSync(path.join(input.assets,'static/index-aa.js'),'utf8'),'// Vue')
  assert.deepEqual(fs.readdirSync(out).sort(),[
    'a.wasm','b.wasm','basis.js','basis_transcoder.js','basis_transcoder.wasm','composeResources','dndshare.js','sheet-go.js','sheet-loader.js','sheet-worker.js','sheet.wasm','start.js','start.js.br','start.js.gz'
  ])
  const second = fixture(t)
  fs.appendFileSync(path.join(input.compose,'composeResources/logo.webp'),'changed')
  manifest(input.compose)
  assert.notEqual(first.prefix,stageWebClient({...second,compose:input.compose,client:'split'}).prefix)
})

test('sheet engine is mandatory and immutable before the site is switched', t => {
  for(const name of ['sheet-go.js','sheet-loader.js','sheet-worker.js','sheet.wasm']){
    const input=fixture(t)
    prepare(input.compose)
    const file=path.join(input.compose,name)
    const stage=()=>stageWebClient({...input,client:'split'})
    fs.unlinkSync(file)
    assert.throws(stage,/Incomplete sheet/)
    fs.writeFileSync(file,'broken')
    assert.throws(stage,/Invalid sheet/)
    assert.equal(fs.readFileSync(path.join(input.assets,'index.html'),'utf8'),html)
  }
  const input=fixture(t)
  prepare(input.compose)
  const {prefix}=stageWebClient({...input,client:'split'})
  assert.equal(fs.readFileSync(path.join(input.assets,'index.html'),'utf8'),html)
  const worker=fs.readFileSync(path.join(input.assets,'dnd-worker.js'),'utf8')
  assert.ok(worker.includes('/'+prefix+'/sheet.wasm'))
  const assets=JSON.parse(worker.split('\n')[1].slice('self.assets='.length))
  const integrity=JSON.parse(worker.split('\n')[2].slice('self.integrity='.length))
  const paths=assets.map(asset=>asset.slice(1)).concat('compose.html')
  assert.deepEqual(integrity,paths.map(file=>'sha256-'+createHash('sha256')
    .update(fs.readFileSync(path.join(input.assets,file))).digest('base64')))
  assert.ok(!worker.includes('compose.html'))
})

test('missing or broken KTX2 support never replaces the Vue entry', t => {
  for (const name of ['basis.js','basis_transcoder.js','basis_transcoder.wasm']) {
    const input=fixture(t)
    prepare(input.compose)
    const file=path.join(input.compose,name)
    const stage=()=>stageWebClient({...input,client:'split'})
    fs.unlinkSync(file)
    assert.throws(stage,/Incomplete Basis/)
    fs.writeFileSync(file,'broken')
    assert.throws(stage,/Invalid Basis/)
    assert.equal(fs.readFileSync(path.join(input.assets,'index.html'),'utf8'),html)
  }
})

test('the transcoder participates in the versioned asset prefix', t => {
  const input=fixture(t)
  prepare(input.compose)
  const first=stageWebClient({...input,client:'split'})
  const start=fs.readFileSync(path.join(input.assets,first.prefix,'start.js'),'utf8')
  assert.ok(start.includes("load('basis.js')"))
  assert.ok(!start.includes("new URL('basis_transcoder.js'"))
  fs.appendFileSync(path.join(input.compose,'basis_transcoder.js'),' changed')
  manifest(input.compose)
  const other=fixture(t)
  assert.notEqual(stageWebClient({...other,compose:input.compose,client:'split'}).prefix,first.prefix)
})

test('Compose bundle has its own entry, independent of Vue chunks and HTML', t=>{
  const input=fixture(t)
  prepare(input.compose)
  const first=stageWebClient({...input,client:'split'})
  const other=fixture(t)
  fs.writeFileSync(path.join(other.assets,'index.html'),html+'<script src="/other-script.js"></script>')
  const second=stageWebClient({...other,compose:input.compose,client:'split'})
  assert.equal(first.prefix,second.prefix)
  const entry=fs.readFileSync(path.join(other.assets,'compose.html'),'utf8')
  assert.ok(!entry.includes('other-script') && entry.includes('data-alternate="https://dndshare.ru"'))
  assert.match(entry,/lang="ru"/)
  const bare=path.join(other.assets,'bare')
  const standalone=stageComposeBundle({assets:bare,compose:input.compose})
  assert.notEqual(first.prefix,standalone.prefix)
  assert.deepEqual(fs.readdirSync(bare).sort(),['compose.html','dnd-worker.js','static'])
  const page=fs.readFileSync(path.join(bare,'compose.html'),'utf8')
  assert.ok(page.includes('data-alternate=""') && !page.includes('@BUNDLE@'))
  assert.ok(page.includes('/'+standalone.prefix+'/start.js'))
  const primary=stageComposeBundle({assets:path.join(bare,'candidate'),compose:input.compose,alternate:'legacy'})
  assert.notEqual(standalone.prefix,primary.prefix)
  assert.ok(fs.readFileSync(path.join(bare,'candidate/compose.html'),'utf8').includes('https://legacy.dndshare.ru'))
  assert.throws(()=>stageComposeBundle({assets:bare,compose:input.compose,alternate:'unknown'}), /fallback site/)
})

test('obsolete, omitted or unverified assets cannot enter a release', t=>{
  for (const kind of ['stale','absent','missing rule','garbage']){
    const {assets,compose}=fixture(t)
    prepare(compose)
    const file=path.join(compose,'composeResources/ru.dndshare.resources/files/red.json')
    if(kind==='stale')fs.appendFileSync(file,' ')
    if(kind==='absent'||kind==='missing rule')fs.unlinkSync(file)
    if(kind==='missing rule')manifest(compose)
    if(kind==='garbage')fs.writeFileSync(path.join(compose,'worker.js'),'old worker')
    assert.throws(()=>stageComposeBundle({assets,compose}),/distribution|Missing shared resource/)
    assert.deepEqual(fs.readdirSync(assets).sort(),['index.html','static'])
    assert.equal(fs.readFileSync(path.join(assets,'index.html'),'utf8'),html)
  }
})

test('primary isolates the old entry and standalone refuses to ship browser assets from Vue',t=>{
  const input=fixture(t)
  prepare(input.compose)
  const {assets,compose}=input
  assert.throws(()=>stageWebClient({...input,client:'standalone'}),/empty web root/)
  const primary=stageWebClient({...input,client:'primary'})
  assert.equal(fs.readFileSync(path.join(assets,'legacy.html'),'utf8'),html)
  assert.equal(fs.existsSync(path.join(assets,'index.html')),false)
  assert.match(fs.readFileSync(path.join(assets,'compose.html'),'utf8'),/data-alternate="https:\/\/legacy\.dndshare\.ru"/)
  assert.throws(()=>stageWebClient({...input,client:'primary'}),/already staged/)
  const bare=path.join(path.dirname(assets),'bare')
  fs.mkdirSync(bare)
  fs.writeFileSync(path.join(bare,'build-info.json'),'{}')
  const retired=stageWebClient({client:'standalone',assets:bare,compose})
  assert.notEqual(retired.prefix,primary.prefix)
  assert.deepEqual(fs.readdirSync(bare).sort(),['build-info.json','compose.html','dnd-worker.js','static'])
  assert.deepEqual(fs.readdirSync(path.join(bare,'static')),[retired.prefix.slice(7)])
  assert.match(fs.readFileSync(path.join(bare,'compose.html'),'utf8'),/data-alternate=""/)
})

test('encoded siblings decode exactly, stay outside the worker manifest and hint only the startup pair',t=>{
  const input=fixture(t)
  prepare(input.compose)
  const font='composeResources/body.ttf'
  const rules='composeResources/ru.dndshare.resources/files/creation.json'
  fs.writeFileSync(path.join(input.compose,font),Buffer.alloc(5000,17))
  fs.writeFileSync(path.join(input.compose,rules),JSON.stringify({name:'abc'.repeat(2200)}))
  fs.appendFileSync(path.join(input.compose,'dndshare.js'),'x'.repeat(5100))
  manifest(input.compose)
  const {prefix}=stageWebClient({...input,client:'split'})
  const read=name=>fs.readFileSync(path.join(input.assets,prefix,name))
  const worker=fs.readFileSync(path.join(input.assets,'dnd-worker.js'),'utf8')
  for(const file of [font,rules,'start.js','dndshare.js']){
    assert.deepEqual(brotliDecompressSync(read(file+'.br')),read(file))
    assert.deepEqual(gunzipSync(read(file+'.gz')),read(file))
    assert.ok(!worker.includes(file+'.br') && !worker.includes(file+'.gz'))
  }
  const start=read('start.js').toString()
  assert.match(start,/for\(const file of \["a\.wasm","b\.wasm"\]\)/)
  assert.ok(start.indexOf('WebAssembly.validate')<start.indexOf("hint.rel='preload'"))
  assert.ok(!start.includes('sheet.wasm') && !start.includes('basis_transcoder.wasm'))
})

test('startup hints skip WebKit without skipping the runtime bridges',t=>{
  const input=fixture(t)
  prepare(input.compose)
  const {prefix}=stageWebClient({...input,client:'split'})
  const start=fs.readFileSync(path.join(input.assets,prefix,'start.js'),'utf8')
  const base='https://new.dndshare.ru/'+prefix+'/'
  for(const [userAgent,preload] of [
    ['AppleWebKit/605.1.15 Version/26.0 Safari/605.1.15',false],
    ['AppleWebKit/605.1.15 CriOS/150 Mobile',false],
    ['AppleWebKit/605.1.15 FxiOS/151 Mobile',false],
    ['AppleWebKit/537.36 Chrome/158.0.0.0 Safari/537.36',true],
    ['AppleWebKit/537.36 HeadlessChrome/158.0.0.0 Safari/537.36',true],
    ['Gecko/20100101 Firefox/159.0',true],
  ]){
    const nodes=[]
    const document={
      head:{prepend(){},append(node){nodes.push(node)}},
      getElementById:()=>({}),createElement:tag=>({tag}),
    }
    // Stop at the pending bridge requests. No script is fetched or executed.
    runInNewContext(start.replace('import.meta.url',JSON.stringify(base+'start.js')),
      {document,URL,navigator:{userAgent},window:{},WebAssembly:{validate:()=>true}})
    assert.deepEqual(nodes.filter(n=>n.rel==='preload').map(n=>n.href),
      preload?[base+'a.wasm',base+'b.wasm']:[],userAgent)
    assert.deepEqual(nodes.filter(n=>n.tag==='script').map(n=>n.src),
      [base+'basis.js',base+'sheet-loader.js'],userAgent)
  }
})

test('Compose defers only same-frame Tab in the edited backing field and respects a later blur',()=>{
  const start=fs.readFileSync(new URL('./compose-bootstrap.mjs',import.meta.url),'utf8')
  const listeners={}, frames=[], sent=[]
  const root={addEventListener:(type,fn)=>{listeners[type]=fn}}
  const field={isConnected:true,classList:{contains:name=>name==='compose-backing-field'},
    getRootNode:()=>({activeElement:field}),dispatchEvent:event=>sent.push([event.type,event.shiftKey])}
  const document={head:{prepend(){},append(){}},getElementById:()=>root,createElement:()=>({})}
  const env={document,URL,navigator:{userAgent:''},window:{},WebAssembly:{validate:()=>true},
    requestAnimationFrame:fn=>frames.push(fn),
    KeyboardEvent:class {constructor(type,event){this.type=type;this.shiftKey=event.shiftKey}}}
  runInNewContext(start.replace('import.meta.url',"'https://new.dndshare.ru/start.js'"),env)
  env.preserveEditBeforeTab(root)
  function fire(type,extra={}){
    const event={type,key:'Tab',composedPath:()=>[field],preventDefault(){this.blocked=true},
      stopImmediatePropagation(){this.stopped=true},...extra}
    listeners[type](event)
    return Boolean(event.blocked && event.stopped)
  }
  assert.equal(fire('keydown'),false)
  fire('input')
  for(const extra of [{isComposing:true},{ctrlKey:true},{metaKey:true},{altKey:true},{key:'Enter'}, {composedPath:()=>[{}]}])
    assert.equal(fire('keydown',extra),false)
  assert.ok(fire('keydown',{shiftKey:true}))
  assert.ok(fire('keyup',{shiftKey:true}))
  frames.shift()()
  assert.deepEqual(sent,[])
  frames.shift()()
  assert.deepEqual(sent,[['keydown',true],['keyup',true]])
  assert.equal(fire('keydown'),false)
  fire('input')
  assert.ok(fire('keydown'))
  fire('focusout')
  while(frames.length)frames.shift()()
  assert.equal(sent.length,2)
  fire('input',{isComposing:true})
  assert.equal(fire('keydown'),false)
})

test('Firefox commits a same-frame composition once and keeps real preedit updates',()=>{
  const start=fs.readFileSync(new URL('./compose-bootstrap.mjs',import.meta.url),'utf8')
  const listeners={},frames=[],sent=[]
  const root={addEventListener:(type,fn)=>{listeners[type]=fn}}
  const field={isConnected:true,selectionStart:0,selectionEnd:0,
    classList:{contains:name=>name==='compose-backing-field'},
    getRootNode:()=>({activeElement:field}),dispatchEvent:event=>sent.push(event.data)}
  const document={head:{prepend(){},append(){}},getElementById:()=>root,createElement:()=>({})}
  const env={document,URL,navigator:{userAgent:''},window:{},WebAssembly:{validate:()=>true},
    requestAnimationFrame:fn=>frames.push(fn),
    InputEvent:class {constructor(type,event){this.type=type;this.data=event.data}}}
  runInNewContext(start.replace('import.meta.url',"'https://new.dndshare.ru/start.js'"),env)
  env.coordinateFirefoxComposition(root)
  const fire=(type,extra={})=>{
    const event={type,composedPath:()=>[field],stopPropagation(){this.stopped=true},...extra}
    listeners[type](event)
    return Boolean(event.stopped)
  }
  const composing={inputType:'insertCompositionText',isComposing:true,data:'Мира'}
  for(let n=0;n<2;n++){
    fire('compositionstart')
    assert.ok(fire('beforeinput',composing))
    assert.ok(!fire('compositionend',{data:composing.data}))
    frames.shift()()
    assert.deepEqual(sent,[])
  }
  fire('compositionstart')
  assert.ok(fire('beforeinput',composing))
  frames.shift()()
  assert.deepEqual(sent,['Мира'])
  assert.ok(!fire('beforeinput',{...composing,data:'Миранда'}))
  fire('compositionend',{data:'Миранда'})
  fire('compositionstart')
  assert.ok(fire('beforeinput',composing))
  fire('focusout')
  frames.shift()()
  assert.equal(sent.length,1)
  fire('compositionstart')
  assert.ok(!fire('beforeinput',{inputType:'insertText',data:'А'}))
  frames.shift()()
  field.selectionEnd=3
  fire('compositionstart')
  assert.ok(!fire('beforeinput',composing))
})
