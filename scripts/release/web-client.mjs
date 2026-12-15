import fs from 'node:fs'
import path from 'node:path'
import {createHash} from 'node:crypto'
import {fileURLToPath} from 'node:url'

const root = fileURLToPath(new URL('../../', import.meta.url))

export function webClient(value) {
  const name = value.trim()
  if (name !== 'vue' && name !== 'compose') throw new Error('deploy/web-client must contain vue or compose')
  return name
}

// Preserve established deep links and query parameters in Vue until their
// equivalents are verified. The preview uses hash routing from the site root.
export function useCompose({pathname, search, hash}, supported) {
  return supported && pathname === '/' && !search && (!hash || hash.startsWith('#/'))
}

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
    else if (name.startsWith('composeResources/') || applicationWasm.test(name) || basisFiles.includes(name) ||
      ['dndshare.js', 'dndshare.js.LICENSE.txt'].includes(name)) result.push(name)
  }
  return result.sort()
}

function webLoader(vueScript, vueStyle) {
  return `const useCompose = ${useCompose.toString()}
const root = document.getElementById('app')
const vue = () => {
  const link = document.createElement('link')
  link.rel = 'stylesheet'
  link.href = ${JSON.stringify(vueStyle)}
  document.head.append(link)
  return import(${JSON.stringify(vueScript)})
}
// Minimal module containing a GC struct type. Mere presence of WebAssembly is insufficient.
const supportsWasm = typeof WebAssembly !== 'undefined' &&
  WebAssembly.validate(new Uint8Array([0,97,115,109,1,0,0,0,1,3,1,95,0]))
if (!useCompose(location, supportsWasm)) {
  vue()
} else {
  const base = document.createElement('base')
  base.href = new URL('./', import.meta.url).href
  document.head.prepend(base)
  document.documentElement.lang = 'ru'
  document.body.className = ''
  root.id = 'dnd-root'
  root.style.cssText = 'position:relative;width:100%;height:100%'
  document.documentElement.style.cssText = document.body.style.cssText =
    'margin:0;width:100%;height:100%;background:#1a1a1e;overflow:hidden'
  const fallback = () => location.replace('/?client=vue')
  // Load the small bridge before the app. It fetches the actual transcoder
  // only on first use of a KTX2 texture, relative to the versioned base.
  const bridge = document.createElement('script')
  bridge.src = new URL('basis.js', base.href).href
  bridge.onerror = fallback
  bridge.onload = () => {
    if (typeof window.dndDecodeBasis !== 'function') return fallback()
    const script = document.createElement('script')
    script.src = new URL('dndshare.js', base.href).href
    script.onerror = fallback
    document.head.append(script)
  }
  document.head.append(bridge)
}
`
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
  const loader = webLoader(modules[0][1], styles[0][1])
  const digest = createHash('sha256').update(loader)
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
  }
  fs.writeFileSync(path.join(target, 'start.js'), loader, {flag: 'wx'})
  // No service worker at /. Already opened tabs retain their versioned files.
  const html = original.replace(styles[0][0], '').replace(modules[0][0],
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
