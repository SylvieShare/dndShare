import assert from 'node:assert/strict'
import {test} from 'node:test'
import fs from 'node:fs'
import path from 'node:path'
import os from 'node:os'
import {stageWebClient, webClient} from './web-client.mjs'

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
function prepare(compose) {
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
    'a.wasm','b.wasm','basis.js','basis_transcoder.js','basis_transcoder.wasm','composeResources','dndshare.js','sheet-go.js','sheet-loader.js','sheet-worker.js','sheet.wasm','start.js'
  ])
  const second = fixture(t)
  fs.appendFileSync(path.join(input.compose,'composeResources/logo.webp'),'changed')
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
  const other=fixture(t)
  assert.notEqual(stageWebClient({...other,compose:input.compose,client:'split'}).prefix,first.prefix)
})
