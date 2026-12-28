import {check as checkParity} from '../parity/check.mjs'
import fs from 'node:fs'
import {createHash} from 'node:crypto'
import {checkComponents} from '../vendor/android-share-ui/catalog/check-components.mjs'
import path from 'node:path'
import {fileURLToPath} from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
checkParity()
const problems = []
const codec=JSON.parse(fs.readFileSync(path.join(root,'texture/web/checksums.json'),'utf8'))
for(const file of ['basis_transcoder.js','basis_transcoder.wasm','three.txt']){
  const expected=codec[file]
  const digest=createHash('sha256').update(fs.readFileSync(path.join(root,'texture/web',file))).digest('hex')
  if(digest!==expected)problems.push('Unexpected decoder or licence: '+file)
}
for(const file of ['build.gradle.kts','settings.gradle.kts',...['androidApp','catalog','rules','data','shared'].map(m=>m+'/build.gradle.kts')]){
  if(/\b(?:frontend|native)[\\/]/.test(fs.readFileSync(path.join(root,file),'utf8')))
    problems.push('Legacy client input in '+file)
}
// Comparisons and one-off importers may read Vue. Standalone smoke tools must
// work from a clean checkout with only the frozen release for rollback.
for(const file of fs.readdirSync(path.join(root,'scripts'))){
  if(!file.endsWith('.mjs') || /^(?:export-|compare-|audit-frontend\.|vue-rules\.)/.test(file))continue
  const source=fs.readFileSync(path.join(root,'scripts',file),'utf8')
  if(/['"`](?:[.\w-]+[\\/])*(?:(?:frontend|native)[\\/]|frontend['"`]|creation-parity[\\/]snapshot\.json|vue-rules\.mjs['"`])/.test(source))
    problems.push('Legacy client input in scripts/'+file)
}
console.log('Shared UI documentation:',checkComponents(),'public functions')
const graph = {catalog: ['shared'], rules: [], data: ['rules'], shared: ['share-ui','data'], androidApp: ['shared']}
const manifest = fs.readFileSync(path.join(root,'androidApp/src/main/AndroidManifest.xml'), 'utf8')
if (manifest.includes('android.permission.REQUEST_INSTALL_PACKAGES')) problems.push('Preview cannot request package installation')
let count = 0

for (const [module, expected] of Object.entries(graph)) {
  const script = fs.readFileSync(path.join(root,module,'build.gradle.kts'), 'utf8')
  const deps = [...script.matchAll(/project\(":([\w-]+)"\)/g)].map(match=>match[1])
  if (deps.sort().join() !== expected.sort().join()) problems.push(module + ' dependencies: ' + deps)
  const src = path.join(root,module,'src',['androidApp','catalog'].includes(module)?'main':'commonMain','kotlin')
  for (const file of fs.readdirSync(src, {recursive:true}).filter(name=>name.endsWith('.kt'))) {
    const source = fs.readFileSync(path.join(src,file),'utf8')
    count++
    if (source.trimEnd().split('\n').length > 600) problems.push(file+' exceeds 600 lines')
    if(['androidApp','catalog'].includes(module))continue
    for (const [,name] of source.matchAll(/^import\s+([^\s]+)/gm)) {
      const owner = file.split(path.sep).at(-2)
      const importedFeature = name.match(/^ru\.dndshare\.preview\.([a-z]+)\./)?.[1]
      if (module==='shared' && importedFeature && owner!==importedFeature && path.basename(file)!=='App.kt')
        problems.push(file+' imports another feature '+name)
      if (/^(java|javax|android|platform|kotlin\.js|kotlinx\.cinterop)\./.test(name)) problems.push(file+' platform import '+name)
      if (module!=='shared' && /^(androidx|org\.jetbrains\.compose|ru\.sylvieshare|ru\.dndshare\.preview)\./.test(name))
        problems.push(file+' UI dependency '+name)
      if (module==='rules' && name.startsWith('ru.dndshare.data.')) problems.push(file+' data import '+name)
    }
    // Keep controls with an established design-system equivalent in the UI library.
    if (module==='shared') {
      const direct=/^\s*(?:androidx\.compose\.material3\.)?(AlertDialog|DropdownMenu|OutlinedButton|Button|TextButton|OutlinedTextField|TextField|Switch|Checkbox|FilterChip|TabRow|ModalBottomSheet|HorizontalPager|RadioButton|IconButton)\s*\(/gm
      for(const [,name] of source.matchAll(direct)) problems.push(file+' uses '+name+' directly. See compose/UI.md and android-share-ui/COMPONENTS.md')
    }
    if (module==='shared' && /\b(fetch|exchange|HttpURLConnection|URLSession)\s*\(/.test(source))
      problems.push(file+' network access in presentation')
  }
}
if(problems.length) throw Error(problems.join('\n'))
console.log('Architecture OK. Checked '+count+' Kotlin files in '+Object.keys(graph).length+' modules.')

// Informational audit. A name with no other textual occurrence is a prompt
// for manual review, never a build failure or a reason to delete an API.
if(process.argv.includes('--report')) {
  const modules={},sizes=[],definitions=[],production=new Map(),tests=new Map()
  for (const module of Object.keys(graph)) {
    const dir=path.join(root,module,'src')
    const entry=modules[module]={files:0,lines:0}
    for(const relative of fs.readdirSync(dir,{recursive:true}).filter(file=>file.endsWith('.kt'))) {
      const area=relative.split(path.sep)[0]
      const text=fs.readFileSync(path.join(dir,relative),'utf8')
      const test=/test/i.test(area)
      const names=test?tests:production
      for(const token of text.match(/[A-Za-z_][A-Za-z_0-9]*/g)||[]) names.set(token,(names.get(token)||0)+1)
      if(test)continue
      const file=module+'/'+relative.split(path.sep).join('/')
      const lines=text.trimEnd().split('\n').length
      entry.files++
      entry.lines+=lines
      sizes.push({file,lines})
      if(area!=='commonMain')continue
      const signature=/^(?:(?:private|internal|public|inline|tailrec|operator|suspend|infix) )*fun (?:<[^>]+> )?(?:[A-Za-z0-9_<>?, ]+\.)?([A-Za-z0-9_]+)\s*\(/gm
      for(const [,name] of text.matchAll(signature)) definitions.push({file,name})
    }
  }
  const implicit=new Set(['main','invoke','iterator','get','set','compareTo','component1','component2','component3'])
  const review=definitions.filter(({name})=>!implicit.has(name) && production.get(name)===1)
    .map(row=>({...row,testMentions:tests.get(row.name)||0}))
  console.log(JSON.stringify({modules,largest:sizes.sort((a,b)=>b.lines-a.lines).slice(0,12),review},null,2))
}
