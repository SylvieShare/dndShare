import test from 'node:test'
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
  return {temp,frontend,updates,manifest,read,rewrite}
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
