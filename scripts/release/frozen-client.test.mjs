import test from 'node:test'
import {execFileSync} from 'node:child_process'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import {generateKeyPairSync,sign} from 'node:crypto'
import {gunzipSync} from 'node:zlib'
import {backendHash,checkedClient,materialize} from './frozen-client.mjs'
import {digest,fingerprints,readVersions,root} from './metadata.mjs'

const key=generateKeyPairSync('ec',{namedCurve:'prime256v1'})
function fixture(t) {
  const temp=fs.mkdtempSync(path.join(os.tmpdir(),'dnd-bridge-'))
  t.after(()=>fs.rmSync(temp,{recursive:true,force:true}))
  const frontend=path.join(temp,'frontend'), updates=path.join(temp,'updates')
  fs.mkdirSync(path.join(frontend,'static'),{recursive:true})
  fs.mkdirSync(updates)
  const versions=readVersions()
  const metadata={...versions.frontend,commitSha:'a'.repeat(40),apiContract:versions.contracts.api,
    dataContract:versions.contracts.data,nativeRuntime:versions.fingerprints.android,sourceHash:versions.fingerprints.frontend}
  const archive=Buffer.from('test bundle')
  const bundleSha256=digest(archive)
  fs.writeFileSync(path.join(updates,bundleSha256+'.zip'),archive)
  const files=[]
  for(const [name,value] of Object.entries({'build-info.json':JSON.stringify(metadata),'index.html':'home','static/test.js':'x'.repeat(5000)})){
    fs.writeFileSync(path.join(frontend,name),value)
    files.push({path:name,size:value.length,sha256:digest(value)})
  }
  const manifest={...metadata,format:1,applicationId:'ru.dndshare.client',bundleSha256,bundleBytes:archive.length,
    unpackedBytes:files.reduce((sum,f)=>sum+f.size,0),files}
  const rewrite=()=>{
    const bytes=Buffer.from(JSON.stringify(manifest))
    fs.writeFileSync(path.join(updates,'latest.json'),JSON.stringify({
      payload:bytes.toString('base64'),signature:sign('sha256',bytes,key.privateKey).toString('base64')}))
  }
  rewrite()
  const read=()=>checkedClient({frontend,updates},versions,key.publicKey)
  const bindCommit=commitSha=>{
    const data=JSON.stringify({...metadata,commitSha})
    fs.writeFileSync(path.join(frontend,'build-info.json'),data)
    manifest.commitSha=commitSha
    const entry=files.find(f=>f.path==='build-info.json')
    assert.equal(entry.size,data.length)
    entry.sha256=digest(data)
    rewrite()
  }
  return {temp,frontend,updates,manifest,read,rewrite,bindCommit}
}

test('backend identity agrees with the full pipeline', {skip:!fs.existsSync(path.join(root,'frontend/package-lock.json'))},()=>{
  assert.equal(backendHash(),fingerprints().backend)
})

test('only signed files enter the snapshot and compression uses verified bytes',t=>{
  const {temp,frontend,read}=fixture(t)
  fs.writeFileSync(path.join(frontend,'static/test.js.gz'),'untrusted')
  fs.writeFileSync(path.join(frontend,'unexpected.js'),'untrusted')
  const output=path.join(temp,'snapshot')
  const client=read()
  materialize(client,output,true)
  assert.deepEqual(fs.readdirSync(path.join(output,'frontend')).sort(),['build-info.json','index.html','static'])
  assert.deepEqual(gunzipSync(fs.readFileSync(path.join(output,'frontend/static/test.js.gz'))),client.entries.get('static/test.js'))
  assert.deepEqual(fs.readFileSync(path.join(output,'updates/latest.json')),client.envelope)
  assert.throws(()=>materialize(client,output),/EEXIST/)
})

test('rejects a changed file, archive, or signature',t=>{
  for(const kind of ['file','archive','signature']){
    const {frontend,updates,manifest,read}=fixture(t)
    if(kind==='file')fs.writeFileSync(path.join(frontend,'index.html'),'xxxx')
    if(kind==='archive')fs.appendFileSync(path.join(updates,manifest.bundleSha256+'.zip'),'!')
    if(kind==='signature'){
      const name=path.join(updates,'latest.json')
      const envelope=JSON.parse(fs.readFileSync(name))
      envelope.signature=Buffer.from('invalid').toString('base64')
      fs.writeFileSync(name,JSON.stringify(envelope))
    }
    assert.throws(read,/mismatch|signature/)
  }
})

test('even a valid signature cannot override the release contract or reserved paths',t=>{
  for(const field of ['format','applicationId','version','build','nativeRuntime','sourceHash','apiContract','dataContract']){
    const {manifest,read,rewrite}=fixture(t)
    manifest[field]='different'
    rewrite()
    assert.throws(read,/release or contracts/)
  }
  for(const name of ['../file','/index.html','INDEX.html','static/compose-x/a','compose.html','dnd-worker.js']){
    const {manifest,read,rewrite}=fixture(t)
    manifest.files.push({...manifest.files[0],path:name})
    rewrite()
    assert.throws(read,/legacy path/)
  }
})

test('version and prepare a server from a signed export without Vue or Capacitor sources',t=>{
  const {temp,bindCommit,updates,manifest}=fixture(t)
  const repo=path.join(temp,'server checkout')
  const write=(name,body)=>{
    fs.mkdirSync(path.dirname(path.join(repo,name)),{recursive:true})
    fs.writeFileSync(path.join(repo,name),body)
  }
  for(const name of ['versions','metadata','version-policy','web-client','frozen-client']){
    const source='scripts/release/'+name+'.mjs'
    write(source,fs.readFileSync(path.join(root,source)))
  }
  write('go.mod','module sample\n')
  write('go.sum','')
  write('main.go','package main\n')
  write('deploy/web-client','standalone\n')
  write('release/versions.json',JSON.stringify(readVersions()))
  write('release/frontend-ota-public.pem',key.publicKey.export({format:'pem',type:'spki'}))
  const opts={cwd:repo,encoding:'utf8',stdio:'pipe'}
  const git=(...args)=>execFileSync('git',['-c','user.name=Release Test','-c','user.email=test@example.invalid',
    '-c','commit.gpgSign=false','-c','core.autocrlf=false',...args],opts).trim()
  const run=(...args)=>execFileSync(process.execPath,['scripts/release/versions.mjs',...args],opts)
  const versions=()=>JSON.parse(fs.readFileSync(path.join(repo,'release/versions.json')))
  git('init','-q')
  git('add','.')
  git('commit','-qm','Initial fixture')
  bindCommit(git('rev-parse','HEAD'))
  const frozen=['--frozen-client',temp]
  const before=versions()
  assert.throws(()=>run('--bump'),/use --frozen-client/)
  assert.deepEqual(versions(),before)
  assert.throws(()=>run('--check',...frozen),/Changed release inputs: backend/)
  assert.match(run('--bump',...frozen),/Versions recorded: backend/)
  const after=versions()
  assert.match(run('--bump',...frozen),/already match/)
  assert.deepEqual(versions(),after)
  assert.equal(after.backend.build,before.backend.build+1)
  assert.deepEqual(after.frontend,before.frontend)
  assert.deepEqual(after.android,before.android)
  assert.deepEqual(after.contracts,before.contracts)
  assert.equal(after.fingerprints.android,before.fingerprints.android)
  assert.equal(after.fingerprints.frontend,before.fingerprints.frontend)
  git('commit','-qam','Version server')
  assert.match(run('--check',...frozen),/versions match/)
  const output=path.join(temp,'prepared')
  execFileSync(process.execPath,['scripts/release/frozen-client.mjs','--prepare',temp,output],opts)
  const info=JSON.parse(fs.readFileSync(path.join(output,'release-info.json')))
  assert.equal(info.backend.sourceHash,after.fingerprints.backend)
  assert.equal(info.backend.commitSha,git('rev-parse','HEAD'))
  assert.equal(info.webClient,'standalone')
  assert.equal(info.frontend.commitSha,manifest.commitSha)
  assert.equal(info.frozenBundle,manifest.bundleSha256+'.zip')
  bindCommit('a'.repeat(40))
  assert.throws(()=>run('--bump',...frozen),/merge-base/)
  bindCommit(info.frontend.commitSha)
  write('native/androidApp/build.gradle.kts','partial')
  assert.throws(()=>execFileSync(process.execPath,['scripts/release/frozen-client.mjs','--prepare',temp,path.join(temp,'partial')],opts),/Incomplete legacy source trees/)
  assert.equal(fs.existsSync(path.join(temp,'partial')),false)
  fs.unlinkSync(path.join(repo,'native/androidApp/build.gradle.kts'))
  write('internal/example.go','package example\n')
  assert.throws(()=>run('--check',...frozen),/Changed release inputs: backend/)
  for(const part of ['frontend','android'])assert.throws(()=>run('--bump','--force='+part,...frozen),/Cannot bump/)
  assert.throws(()=>run('--bump','--frozen-client'),/Expected --frozen-client/)
  write('deploy/web-client','vue')
  assert.throws(()=>run('--bump',...frozen),/requires Compose/)
  write('deploy/web-client','standalone')
  write('native/androidApp/build.gradle.kts','partial')
  assert.throws(()=>run('--bump',...frozen),/Incomplete legacy source trees/)
  fs.writeFileSync(path.join(updates,manifest.bundleSha256+'.zip'),'damaged')
  assert.throws(()=>run('--bump',...frozen),/archive mismatch/)
  assert.deepEqual(versions(),after)
})
