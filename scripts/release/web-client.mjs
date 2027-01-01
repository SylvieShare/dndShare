import fs from 'node:fs'
import path from 'node:path'
import {brotliCompressSync,constants,gzipSync} from 'node:zlib'
import {createHash} from 'node:crypto'
import {fileURLToPath} from 'node:url'

const root = fileURLToPath(new URL('../../', import.meta.url))

export function webClient(value) {
  const name = value.trim()
  if (!['vue','split','primary','standalone'].includes(name)) throw new Error('Unknown deploy/web-client mode')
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

// A partially refreshed dist can still contain two valid Wasm files. Match the complete
// build manifest before copying any file or assigning an immutable release prefix.
function verifyDistribution(compose,names) {
  const worker=fs.readFileSync(path.join(compose,'worker.js'),'utf8')
  const header=/^self\.version = '([a-f0-9]{64})'\nself\.files = (\[[^\n]+\])\n/.exec(worker)
  if(!header)throw Error('Missing Compose distribution manifest')
  const paths=JSON.parse(header[2])
  const expected=[...names,'index.html','register.js'].sort()
  if(paths.length!==expected.length || expected.some((name,i)=>name!==paths[i]))
    throw Error('Compose distribution inventory mismatch')
  const resource='composeResources/ru.dndshare.resources/'
  const rules=['creation','red','rules-2014','rules-2024','rules-red','turn-2014','turn-2024'].map(name=>'files/'+name+'.json')
  for(const name of ['drawable/brand_mark.webp',...rules]){
    if(!names.includes(resource+name))throw Error('Missing shared resource: '+name)
  }
  const hash=createHash('sha256').update(worker.slice(header[0].length))
  for(const name of expected)hash.update(name).update(fs.readFileSync(path.join(compose,name)))
  if(hash.digest('hex')!==header[1])throw Error('Compose distribution version mismatch')
}

export function stageWebClient({client, assets, compose}) {
  const choice = webClient(client)
  const index = path.join(assets, 'index.html')
  if (choice === 'vue') return {client: choice}
  const legacy=path.join(assets,'legacy.html')
  if(fs.existsSync(legacy))throw Error('Legacy entry already staged')
  if(choice==='standalone'){
    if(fs.readdirSync(assets).some(name=>!['.gitkeep','build-info.json'].includes(name)))
      throw Error('Standalone requires an empty web root without legacy assets')
    return {client:choice,...stageComposeBundle({assets,compose})}
  }
  const original = fs.readFileSync(index, 'utf8')
  const modules = [...original.matchAll(/<script type="module"[^>]* src="(\/static\/[\w.-]+\.js)"><\/script>/g)]
  const styles = [...original.matchAll(/<link rel="stylesheet"[^>]* href="(\/static\/[\w.-]+\.css)">/g)]
  if (modules.length !== 1 || styles.length !== 1 || !original.includes('id="app"')) {
    throw new Error('Unexpected Vue entry point')
  }
  for (const asset of [modules[0][1], styles[0][1]]) {
    if (!fs.statSync(path.join(assets, asset)).isFile()) throw new Error('Missing Vue asset: ' + asset)
  }
  const bundle=stageComposeBundle({assets,compose,alternate:choice==='primary'?'legacy':'main'})
  if(choice==='primary')fs.renameSync(index,legacy)
  return {client:choice,...bundle}
}

// A switch rehearsal stages identical Wasm for several hosts. Reuse the encoded
// bytes within that process and keep them out of the offline asset inventory.
const encodings=new Map()
function compressAsset(destination,bytes) {
  if(bytes.length<=4096 || !/\.(?:js|wasm|ttf|json)$/.test(destination))return
  const hash=createHash('sha256').update(bytes).digest('hex')
  if(!encodings.has(hash)){
    const br=brotliCompressSync(bytes,{params:{
      [constants.BROTLI_PARAM_QUALITY]:11,
      [constants.BROTLI_PARAM_LGWIN]:24,
    }})
    encodings.set(hash,{br,gz:gzipSync(bytes,{level:9})})
  }
  for(const [suffix,body] of Object.entries(encodings.get(hash))) {
    if(body.length<bytes.length)fs.writeFileSync(destination+'.'+suffix,body,{flag:'wx'})
  }
}

// Produce the complete host-specific Compose entry without loading or rewriting a Vue file.
// The server selects compose.html and dnd-worker.js together. No alternate after retirement.
export function stageComposeBundle({assets,compose,alternate='none'}) {
  const origins=new Map([['none',''],['main','https://dndshare.ru'],['legacy','https://legacy.dndshare.ru']])
  if(!origins.has(alternate))throw Error('Unknown fallback site')
  const template=fs.readFileSync(new URL('./compose-entry.html',import.meta.url),'utf8')
    .replace('@ALTERNATE@',origins.get(alternate))
  for (const name of ['compose.html','dnd-worker.js']) {
    if (fs.existsSync(path.join(assets,name))) throw Error('Compose entry already staged: '+name)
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
  verifyDistribution(compose,names)
  const loader = fs.readFileSync(new URL('./compose-bootstrap.mjs',import.meta.url),'utf8')
    .replace('/* application wasm */',wasm.map(file=>JSON.stringify(file)).join(','))
  const worker = fs.readFileSync(new URL('./compose-worker.js',import.meta.url),'utf8')
  const integrity=[]
  const sri=bytes=>'sha256-'+createHash('sha256').update(bytes).digest('base64')
  const digest = createHash('sha256').update(loader).update(worker).update(template)
  for (const file of names) {
    const bytes = fs.readFileSync(path.join(compose, file))
    if (!bytes.length) throw new Error('Empty Compose file: ' + file)
    const hash=createHash('sha256').update(bytes).digest()
    integrity.push('sha256-'+hash.toString('base64'))
    digest.update(file).update('\0').update(hash)
  }
  const prefix = 'static/compose-' + digest.digest('hex').slice(0, 24)
  const target = path.join(assets, prefix)
  fs.mkdirSync(path.join(assets,'static'),{recursive:true})
  fs.mkdirSync(target)
  for (const file of names) {
    const destination = path.join(target, file)
    fs.mkdirSync(path.dirname(destination), {recursive: true})
    fs.copyFileSync(path.join(compose, file), destination, fs.constants.COPYFILE_EXCL)
    compressAsset(destination,fs.readFileSync(destination))
  }
  fs.writeFileSync(path.join(target, 'start.js'), loader, {flag: 'wx'})
  compressAsset(path.join(target,'start.js'),Buffer.from(loader))
  const precache=[...names,'start.js'].map(name=>'/'+prefix+'/'+name)
  const html = template.replaceAll('@BUNDLE@',prefix)
  integrity.push(sri(loader),sri(html))
  fs.writeFileSync(path.join(assets,'dnd-worker.js'),
    'self.bundle='+JSON.stringify(prefix)+'\nself.assets='+JSON.stringify(precache)+'\n'+
    'self.integrity='+JSON.stringify(integrity)+'\n'+worker,{flag:'wx'})
  fs.writeFileSync(path.join(assets, 'compose.html'), html, {flag:'wx'})
  return {prefix}
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  if(process.argv[2]==='--bundle'){
    const [input,output]=process.argv.slice(3)
    if(!input || !output)throw Error('Expected --bundle <Wasm dist> <new directory>')
    const assets=path.resolve(output)
    if(fs.existsSync(assets))throw Error('Bundle output already exists')
    console.log(stageComposeBundle({assets,compose:path.resolve(input)}))
  } else {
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
}
