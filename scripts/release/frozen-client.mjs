// Cutover bridge. The previous web client and its Android update are immutable inputs.
// This path never loads Vite, the Capacitor project, a private key or an npm module.
import fs from 'node:fs'
import path from 'node:path'
import {execFileSync} from 'node:child_process'
import {verify} from 'node:crypto'
import {gzipSync} from 'node:zlib'
import {fileURLToPath} from 'node:url'
import {digest,filesUnder,fingerprints,normalizedSourceBytes,readVersions,root} from './metadata.mjs'
import {verifyEvolution} from './version-policy.mjs'
import {webClient} from './web-client.mjs'

const readKey=()=>fs.readFileSync(path.join(root,'release/frontend-ota-public.pem'),'utf8').replaceAll('\r\n','\n')
const mb=1024*1024

function file(dir,name,limit) {
  let target=dir
  for(const part of name.split('/')){
    target=path.join(target,part)
    if(fs.lstatSync(target).isSymbolicLink())throw Error('Unexpected symlink: '+name)
  }
  const stat=fs.statSync(target)
  if(!stat.isFile() || stat.size>limit)throw Error('Invalid release input: '+name)
  return fs.readFileSync(target)
}

export function checkedClient({frontend,updates},versions=readVersions(),key=readKey()){
  const envelope=file(updates,'latest.json',mb)
  const {payload,signature}=JSON.parse(envelope)
  const bytes=Buffer.from(payload,'base64')
  if(!verify('sha256',bytes,key,Buffer.from(signature,'base64')))throw Error('Invalid legacy client signature')
  const manifest=JSON.parse(bytes)
  const {files,bundleSha256,bundleBytes,unpackedBytes,applicationId,format,...metadata}=manifest
  if(format!==1 || applicationId!=='ru.dndshare.client' || !/^[a-f0-9]{64}$/.test(bundleSha256) ||
     !/^[a-f0-9]{40}$/.test(metadata.commitSha) ||
     metadata.version!==versions.frontend.version || metadata.build!==versions.frontend.build ||
     metadata.sourceHash!==versions.fingerprints.frontend || metadata.nativeRuntime!==versions.fingerprints.android ||
     metadata.apiContract!==versions.contracts.api || metadata.dataContract!==versions.contracts.data)
    throw Error('Legacy client does not match the recorded release or contracts')
  const zip=bundleSha256+'.zip'
  const archive=file(updates,zip,64*mb)
  if(archive.length!==bundleBytes || digest(archive)!==bundleSha256)throw Error('Legacy archive mismatch')
  if(!Array.isArray(files)||files.length>2048)throw Error('Invalid legacy inventory')
  const entries=new Map()
  const seen=new Set()
  let total=0
  for(const {path:name,size,sha256} of files){
    if(typeof name!=='string'||!/^[a-zA-Z0-9_./-]+$/.test(name) ||
       name.split('/').some(s=>!s||s==='.'||s==='..') || seen.has(name.toLowerCase()) ||
       /^(?:compose\.html|dnd-worker\.js|legacy\.html|static\/compose-)/i.test(name) || /\.(gz|br)$/i.test(name))
      throw Error('Invalid legacy path: '+name)
    seen.add(name.toLowerCase())
    const data=file(frontend,name,32*mb)
    total+=data.length
    if(total>128*mb || data.length!==size || digest(data)!==sha256)throw Error('Legacy file mismatch: '+name)
    entries.set(name,data)
  }
  if(total!==unpackedBytes || !entries.has('index.html') || !entries.has('build-info.json'))
    throw Error('Incomplete legacy inventory')
  const info=JSON.parse(entries.get('build-info.json'))
  for(const [name,value] of Object.entries(metadata))if(info[name]!==value)throw Error('Legacy build metadata mismatch: '+name)
  return {metadata,entries,envelope,zip,archive}
}

function write(directory,name,bytes){
  const filename=path.join(directory,name)
  fs.mkdirSync(path.dirname(filename),{recursive:true})
  fs.writeFileSync(filename,bytes,{flag:'wx'})
}

// The export contains exactly the signed inventory, without source files or unsigned sidecars.
export function materialize(client,output,compress=false){
  fs.mkdirSync(output)
  const site=path.join(output,'frontend')
  for(const [name,bytes] of client.entries){
    write(site,name,bytes)
    if(compress && bytes.length>4096 && /\.(js|css|wasm)$/.test(name))write(site,name+'.gz',gzipSync(bytes,{level:9}))
  }
  const updates=path.join(output,'updates')
  write(updates,client.zip,client.archive)
  write(updates,'latest.json',client.envelope)
}

// Keep the existing backend release identity even in a checkout without frontend or native.
// The parity test compares this projection against the full release fingerprint.
export function backendHash(versions=readVersions()){
  const sources=['go.mod','go.sum','main.go',...filesUnder('internal').filter(name=>
    /\.(go|sql)$/.test(name)&&!name.startsWith('internal/assets/dist/')&&!name.startsWith('internal/web/testdata/'))]
  const files=sources.sort().map(name=>[name,digest(normalizedSourceBytes(name,fs.readFileSync(path.join(root,name))))])
  return digest(JSON.stringify({files,extra:{apiContract:versions.contracts.api}}))
}

// Both versioning and preparation must verify the exact same legacy inputs.
// In particular an exported client from an unrelated branch is not a baseline.
export function verifiedFrozenClient(input,versions=readVersions()){
  const mode=webClient(fs.readFileSync(path.join(root,'deploy/web-client'),'utf8'))
  if(mode==='vue')throw Error('Frozen input requires Compose')
  const client=checkedClient({frontend:path.join(input,'frontend'),updates:path.join(input,'updates')},versions)
  execFileSync('git',['merge-base','--is-ancestor',client.metadata.commitSha,'HEAD'],{cwd:root})
  // A full checkout must not silently ignore pending changes in either legacy client.
  const sources = ['frontend/package-lock.json','frontend/src','native/androidApp/build.gradle.kts','native/androidApp/src/main']
  const present = sources.filter(name => fs.existsSync(path.join(root,name)))
  if (present.length && present.length !== sources.length) throw Error('Incomplete legacy source trees')
  if (present.length) {
    const full = fingerprints(versions)
    if (full.frontend !== client.metadata.sourceHash || full.android !== client.metadata.nativeRuntime)
      throw Error('Legacy sources differ from the frozen client')
  }
  return {client,mode}
}

function prepare(input,output){
  const versions=readVersions()
  const git=(...args)=>execFileSync('git',args,{cwd:root,encoding:'utf8'}).trim()
  const commitSha=git('rev-parse','HEAD')
  const sourceHash=backendHash(versions)
  if(sourceHash!==versions.fingerprints.backend)throw Error('Unversioned backend inputs')
  if(git('rev-list','--parents','-n','1','HEAD').includes(' '))verifyEvolution(versions,JSON.parse(git('show','HEAD^:release/versions.json')))
  const {client,mode}=verifiedFrozenClient(input,versions)
  const backend={...versions.backend,commitSha,sourceHash,apiContract:versions.contracts.api}
  if(!/^\d+\.\d+\.\d+$/.test(backend.version)||!Number.isSafeInteger(backend.build)||backend.build<1||
     !Number.isSafeInteger(backend.apiContract)||backend.apiContract<1)throw Error('Invalid server version')
  materialize(client,output,true)
  const release={backend,frontend:client.metadata,android:versions.android,publicKey:readKey(),frozenBundle:client.zip,webClient:mode}
  write(output,'release-info.json',JSON.stringify(release)+'\n')
  const fields={BuildCommit:commitSha,BuildVersion:backend.version,BuildNumber:backend.build,BuildAPIContract:backend.apiContract}
  write(output,'go-flags','-s -w '+Object.entries(fields).map(([field,value])=>'-X dndshare/internal/web.'+field+'='+value).join(' ')+'\n')
}

if(process.argv[1] && path.resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  const [mode,input,output]=process.argv.slice(2)
  if(!input||!output)throw Error('Expected --export <release directory> <new directory> or --prepare <export> <new directory>')
  if(mode==='--export'){
    const client=checkedClient({frontend:path.join(input,'frontend'),updates:path.join(input,'source/internal/clientrelease/updates')})
    materialize(client,output)
    console.log('Verified legacy client',client.metadata.commitSha,client.zip,client.entries.size,'files')
  }else if(mode==='--prepare')prepare(input,output)
  else throw Error('Unsupported legacy client operation')
}
