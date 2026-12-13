// Read-only audit of local ECMAScript entry points. Run after npm ci in frontend.
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..')
const require = createRequire(path.join(root, 'frontend/package.json'))
const { parse: parseVue, babelParse } = require('vue/compiler-sfc')
const files = execFileSync('git', ['ls-files', '-z', 'frontend/src'], {cwd: root, encoding: 'utf8'})
  .split('\0').filter(name => /\.(js|vue|mjs|ts)$/.test(name) && !/(\.spec\.|\.test\.|__tests__)/.test(name))
const graph = new Map(files.map(file => [file, new Set()]))
const lines = new Map()
const unresolved = []
const dynamic = []
const packages = new Map()

function link(file, source) {
  const ref = source.split('?')[0]
  if (!ref.startsWith('@/') && !ref.startsWith('.')) {
    if (!packages.has(ref)) packages.set(ref, new Set())
    packages.get(ref).add(file)
    return
  }
  const base = ref.startsWith('@/') ? 'frontend/src/' + ref.slice(2)
    : path.posix.normalize(path.posix.join(path.posix.dirname(file), ref))
  const candidate = ['', '.vue', '.js', '.ts', '.mjs', '/index.js', '/index.vue'].map(ext => base+ext)
    .find(target => graph.has(target))
  if (candidate) graph.get(file).add(candidate)
  else if (!/\.(css|scss|json|svg|webp|jpg|png|woff2|glb|mp3|md)$/.test(ref)) unresolved.push({file,source})
}

function scan(file, node) {
  if (!node || typeof node !== 'object') return
  if (node.source?.type === 'StringLiteral') link(file, node.source.value)
  if (node.callee?.type === 'Import') {
    if (node.arguments[0]?.type === 'StringLiteral') link(file, node.arguments[0].value)
    else dynamic.push(file)
  }
  if (node.type === 'NewExpression' && node.callee?.name === 'URL' &&
      node.arguments?.[0]?.type === 'StringLiteral' && /\.[cm]?js$/.test(node.arguments[0].value))
    link(file, node.arguments[0].value)
  for (const [key, value] of Object.entries(node)) {
    if (!['comments', 'loc', 'extra', 'tokens', 'trailingComments', 'leadingComments', 'innerComments'].includes(key))
      scan(file, value)
  }
}

for (const file of files) {
  const source = readFileSync(path.join(root, file), 'utf8')
  lines.set(file, source.trimEnd().split('\n').length)
  const vue = file.endsWith('.vue') ? parseVue(source, {filename: file}) : null
  if (vue?.errors.length) throw Error(file + ': ' + vue.errors.join(', '))
  const chunks = vue ? [vue.descriptor.script?.content, vue.descriptor.scriptSetup?.content].filter(Boolean) : [source]
  for (const chunk of chunks) scan(file, babelParse(chunk, {sourceType:'module', plugins:['typescript','importAttributes']}))
}

const reachable = new Set()
function visit(file) {
  if (reachable.has(file)) return
  reachable.add(file)
  for (const target of graph.get(file)) visit(target)
}
visit('frontend/src/main.js')
const incoming = new Map()
for (const [source, targets] of graph) {
  if (!reachable.has(source)) continue
  for (const target of targets) incoming.set(target, (incoming.get(target) || 0) + 1)
}
const routeCount = [...readFileSync(path.join(root, 'frontend/src/app/router.js'), 'utf8').matchAll(/^\s*path:\s*['"]/gm)].length
console.log(JSON.stringify({
  routeCount, files:files.length, reachable:reachable.size,
  candidates:files.filter(file => !reachable.has(file)), dynamic, unresolved,
  mostImported:[...incoming].sort((a,b)=>b[1]-a[1]).slice(0,12),
  over400:[...lines.values()].filter(count=>count>400).length,
  over600:[...lines].filter(([,count])=>count>600),
  external:Object.fromEntries([...packages].map(([key,users])=>[key,users.size])),
}, null, 2))
