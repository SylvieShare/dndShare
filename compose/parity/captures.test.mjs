import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import {bundleId,loadCaptures,sha256} from './captures.mjs'

const png=fs.readFileSync(new URL('../decals/rune.png',import.meta.url))
const width=png.readUInt32BE(16),height=png.readUInt32BE(20)
function fixture(t){
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'dndshare-pairs-'))
  t.after(()=>{
    const base=fs.realpathSync(os.tmpdir())
    const target=fs.realpathSync(dir)
    assert.equal(path.dirname(target),base)
    assert.match(path.basename(target),/^dndshare-pairs-[a-zA-Z0-9]+$/)
    fs.rmSync(target,{recursive:true})
  })
  const pair=key=>[0,1].map(client=>{
    const file=['vue','compose'][client]+'-'+key+'-'+width+'.png'
    fs.writeFileSync(path.join(dir,file),png)
    return {key,client,width,height,scale:1,warnings:[],bundle:sha256(String(client)),imageHash:sha256(png),file}
  })
  const load=(...groups)=>{
    const files=groups.map((rows,index)=>{
      const file=path.join(dir,index+'.json')
      fs.writeFileSync(file,JSON.stringify(rows))
      return file
    })
    return loadCaptures(files,['sheet','attacks'],true)
  }
  return {dir,pair,load}
}

test('one pair must belong to a single run at the same scale',t=>{
  const {pair,load}=fixture(t)
  const rows=pair('sheet')
  assert.equal(load(rows).images.length,2)
  assert.throws(()=>load([rows[0]],[rows[1]]),/Missing matching/)
  rows[1].scale=2
  assert.throws(()=>load(rows),/Mismatched viewport/)
})

test('repeating a scene cannot hide a warning or mix client builds',t=>{
  const {pair,load}=fixture(t)
  const original=pair('sheet'),next=pair('attacks')
  original[1].warnings=['timeout']
  assert.throws(()=>load(original,pair('sheet')),/Duplicate/)
  assert.equal(load(original,next).captures[1].warnings[0],'timeout')
  next[1].bundle=sha256('another build')
  assert.throws(()=>load(original,next),/Mixed bundles/)
})

test('archived pairs are viewable but missing fingerprints cannot count as clean',t=>{
  const {pair,load}=fixture(t)
  const rows=pair('sheet')
  delete rows[1].imageHash
  assert.equal(load(rows).captures[1].warnings.length,1)
  assert.equal(load(rows).images[1].warnings.length,1)
})

test('reject missing, altered or wrongly sized images before reporting coverage',t=>{
  const {dir,pair,load}=fixture(t)
  const rows=pair('sheet')
  rows[1].height++
  assert.throws(()=>load(rows),/dimensions/)
  rows[1].height--
  const file=path.join(dir,rows[1].file)
  const changed=Buffer.from(png)
  changed[32]^=1
  fs.writeFileSync(file,changed)
  assert.throws(()=>load(rows),/Image changed/)
  fs.unlinkSync(file)
  assert.throws(()=>load(rows),/ENOENT/)
  rows[1].file='../escape.png'
  assert.throws(()=>load(rows),/Unexpected image name/)
})

test('a change inside the bundle affects its identifier',t=>{
  const {dir}=fixture(t)
  const nested=path.join(dir,'static')
  fs.mkdirSync(nested)
  const file=path.join(nested,'sheet.wasm')
  fs.writeFileSync(file,'a')
  const before=bundleId(dir)
  fs.writeFileSync(file,'b')
  assert.notEqual(bundleId(dir),before)
})
