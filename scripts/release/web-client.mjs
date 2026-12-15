import fs from 'node:fs'
import path from 'node:path'
import {gzipSync} from 'node:zlib'
import {createHash} from 'node:crypto'
import {fileURLToPath} from 'node:url'

const root = fileURLToPath(new URL('../../', import.meta.url))

export function webClient(value) {
  const name = value.trim()
  if (name !== 'vue' && name !== 'compose') throw new Error('deploy/web-client must contain vue or compose')
  return name
}

const sheetFiles = ['sheet-go.js','sheet-loader.js','sheet-worker.js','sheet.wasm']
const basisFiles = ['basis.js','basis_transcoder.js','basis_transcoder.wasm']
const applicationWasm = /^[a-f0-9]+[.]wasm$/

function collect(directory, prefix = '') {
  const result = []
  for (const entry of fs.readdirSync(directory, {withFileTypes: true})) {
    const name = prefix + entry.name
    if (entry.isSymbolicLink() || !/^[a-zA-Z0-9_./-]+$/.test(name)) {
      throw new Error('Invalid Compose output: ' + name)
    }
    const filename = path.join(directory, entry.name)
    if (entry.isDirectory()) result.push(...collect(filename, name + '/'))
    else if (!entry.isFile()) throw new Error('Unexpected Compose file: ' + name)
    else if (name.startsWith('composeResources/') || applicationWasm.test(name) || basisFiles.includes(name) || sheetFiles.includes(name) ||
      ['dndshare.js', 'dndshare.js.LICENSE.txt'].includes(name)) result.push(name)
  }
  return result.sort()
}

export function stageWebClient({client, assets, compose}) {
  const choice = webClient(client)
  const index = path.join(assets, 'index.html')
  if (choice === 'vue') return {client: choice}
  const original = fs.readFileSync(index, 'utf8')
  const modules = [...original.matchAll(/<script type="module"[^>]* src="(\/static\/[\w.-]+\.js)"><\/script>/g)]
  const styles = [...original.matchAll(/<link rel="stylesheet"[^>]* href="(\/static\/[\w.-]+\.css)">/g)]
  if (modules.length !== 1 || styles.length !== 1 || !original.includes('id="app"')) {
    throw new Error('Unexpected Vue entry point')
  }
  for (const asset of [modules[0][1], styles[0][1]]) {
    if (!fs.statSync(path.join(assets, asset)).isFile()) throw new Error('Missing Vue asset: ' + asset)
  }
  const names = collect(compose)
  const bundle = fs.readFileSync(path.join(compose, 'dndshare.js'), 'utf8')
  const wasm = names.filter(name => applicationWasm.test(name))
  if (!bundle || wasm.length !== 2 || !names.some(name => name.startsWith('composeResources/'))) {
    throw new Error('Incomplete Compose distribution')
  }
  if (!basisFiles.every(name => names.includes(name))) throw new Error('Incomplete Basis Universal distribution')
  const bridge = fs.readFileSync(path.join(compose,'basis.js'),'utf8')
  const transcoder = fs.readFileSync(path.join(compose,'basis_transcoder.js'),'utf8')
  if (!bridge.includes('dndDecodeBasis') || !bridge.includes('basis_transcoder.js') ||
      !transcoder.includes('basis_transcoder.wasm') ||
      !WebAssembly.validate(fs.readFileSync(path.join(compose,'basis_transcoder.wasm'))))
    throw new Error('Invalid Basis Universal distribution')
  for (const file of wasm) {
    const data = fs.readFileSync(path.join(compose, file))
    if (!WebAssembly.validate(data) || !bundle.includes(file)) {
      throw new Error('Invalid or unreferenced Wasm: ' + file)
    }
  }
  if (!sheetFiles.every(name=>names.includes(name))) throw new Error('Incomplete sheet engine')
  const sheetJS = name => fs.readFileSync(path.join(compose,name),'utf8')
  if (!WebAssembly.validate(fs.readFileSync(path.join(compose,'sheet.wasm'))) ||
      !sheetJS('sheet-worker.js').includes('sheet.wasm') || !sheetJS('sheet-worker.js').includes('sheet-go.js') ||
      !sheetJS('sheet-loader.js').includes('sheet-worker.js') || !sheetJS('sheet-go.js').includes('Go = class'))
    throw new Error('Invalid sheet engine')
  const loader = fs.readFileSync(new URL('./compose-bootstrap.mjs',import.meta.url),'utf8')
  const worker = fs.readFileSync(new URL('./compose-worker.js',import.meta.url),'utf8')
  const digest = createHash('sha256').update(loader).update(worker).update(original)
  for (const file of names) {
    const bytes = fs.readFileSync(path.join(compose, file))
    if (!bytes.length) throw new Error('Empty Compose file: ' + file)
    digest.update(file).update('\0').update(createHash('sha256').update(bytes).digest())
  }
  const prefix = 'static/compose-' + digest.digest('hex').slice(0, 24)
  const target = path.join(assets, prefix)
  fs.mkdirSync(target)
  for (const file of names) {
    const destination = path.join(target, file)
    fs.mkdirSync(path.dirname(destination), {recursive: true})
    fs.copyFileSync(path.join(compose, file), destination, fs.constants.COPYFILE_EXCL)
    if (file.endsWith('.wasm') || file.endsWith('.js')) {
      const bytes=fs.readFileSync(destination)
      if (bytes.length>4096) fs.writeFileSync(destination+'.gz',gzipSync(bytes,{level:9}),{flag:'wx'})
    }
  }
  fs.writeFileSync(path.join(target, 'start.js'), loader, {flag: 'wx'})
  const precache=[...names,'start.js'].map(name=>'/'+prefix+'/'+name)
  fs.writeFileSync(path.join(assets,'dnd-worker.js'),
    'self.bundle='+JSON.stringify(prefix)+'\nself.assets='+JSON.stringify(precache)+'\n'+worker,{flag:'wx'})
  // Go selects this original entry only for the legacy host.
  fs.writeFileSync(path.join(assets,'legacy.html'),original,{flag:'wx'})
  const html = original.replace(styles[0][0], '').replace('<html lang="">','<html lang="ru">')
    .replace('id="app"','id="dnd-root"').replace('class="share-app-canvas"','')
    .replace(/<body\b[^>]*>/,'$&<div id="dnd-loading" role="status">DnD Share<span>Загрузка мастерской…</span></div>')
    .replace(modules[0][0],'<style>#dnd-loading{position:fixed;inset:0;z-index:10;pointer-events:none;display:grid;align-content:center;justify-items:center;gap:14px;color:#f1eef9;font:34px Georgia,serif}#dnd-loading span{font:15px system-ui;color:#b9a2ff}html,body,#dnd-root{margin:0;width:100%;height:100%;background:#1a1a1e;overflow:hidden}#dnd-root{position:relative}</style>'+
      '<script data-web-switch type="module" src="/' + prefix + '/start.js"></script>')
  fs.writeFileSync(index, html)
  return {client: choice, prefix}
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const client = webClient(fs.readFileSync(path.join(root, 'deploy/web-client'), 'utf8'))
  if (process.argv[2] === '--name') console.log(client)
  else if (process.argv[2] === '--stage') {
    console.log(stageWebClient({
      client,
      assets: path.join(root, 'internal/assets/dist'),
      compose: path.join(root, 'compose/shared/build/dist/wasmJs/productionExecutable'),
    }))
  } else throw new Error('Expected --name or --stage')
}
