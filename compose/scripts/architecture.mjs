import fs from 'node:fs'
import path from 'node:path'
import {fileURLToPath} from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const problems = []
const graph = {rules: [], data: ['rules'], shared: ['share-ui','data'], androidApp: ['shared']}
const manifest = fs.readFileSync(path.join(root,'androidApp/src/main/AndroidManifest.xml'), 'utf8')
if (manifest.includes('android.permission.REQUEST_INSTALL_PACKAGES')) problems.push('Preview cannot request package installation')
let count = 0

for (const [module, expected] of Object.entries(graph)) {
  const script = fs.readFileSync(path.join(root,module,'build.gradle.kts'), 'utf8')
  const deps = [...script.matchAll(/project\(":([\w-]+)"\)/g)].map(match=>match[1])
  if (deps.sort().join() !== expected.sort().join()) problems.push(module + ' dependencies: ' + deps)
  const src = path.join(root,module,'src',module==='androidApp'?'main':'commonMain','kotlin')
  for (const file of fs.readdirSync(src, {recursive:true}).filter(name=>name.endsWith('.kt'))) {
    const source = fs.readFileSync(path.join(src,file),'utf8')
    count++
    if (source.trimEnd().split('\n').length > 600) problems.push(file+' exceeds 600 lines')
    if(module==='androidApp')continue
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
    if (module==='shared' && /\b(fetch|exchange|HttpURLConnection|URLSession)\s*\(/.test(source))
      problems.push(file+' network access in presentation')
  }
}
if(problems.length) throw Error(problems.join('\n'))
console.log('Architecture OK. Checked '+count+' Kotlin files in '+Object.keys(graph).length+' modules.')
