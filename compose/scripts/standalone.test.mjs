import assert from 'node:assert/strict'
import {test} from 'node:test'
import {execFileSync} from 'node:child_process'
import {mkdtempSync,readFileSync,readdirSync,rmSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import {fileURLToPath} from 'node:url'
import {redFixture,projectedRedStats} from './red-fixture.mjs'
import {applyDocumentPatches} from './fixture-patch.mjs'

const root=fileURLToPath(new URL('../',import.meta.url))
test('content packs without JS dependencies or changes to the profiles',()=>{
  const dir=mkdtempSync(join(tmpdir(),'dndshare-rules-'))
  try {
    const source=join(root,'shared/content/rules')
    execFileSync(process.execPath,[join(root,'scripts/pack-content.mjs'),source,dir],{cwd:dir})
    assert.deepEqual(readdirSync(dir).sort(),readdirSync(source).sort())
    for(const name of readdirSync(dir)){
      const actual=readFileSync(join(dir,name),'utf8')
      assert.equal(actual,JSON.stringify(JSON.parse(readFileSync(join(source,name),'utf8'))))
    }
    const red=JSON.parse(readFileSync(join(dir,'red.json')))
    assert.equal(new Set(red.templates.map(r=>r.key)).size,10)
    assert.ok(red.templates.every(row=>row.tables.length===10 && row.benefits.length===10))
    for(const edition of ['2014','2024']){
      const turn=JSON.parse(readFileSync(join(dir,'turn-'+edition+'.json')))
      assert.equal(turn.entries.length,edition==='2014'?15:17)
    }
  } finally {rmSync(dir,{recursive:true,force:true})}
})

test('the isolated document fixture preserves selector, insertion and ordering semantics',()=>{
  const target=uid=>({idField:'uid',id:uid})
  const doc={items:[{uid:'a',count:1},{uid:'b',count:3}]}
  const result=applyDocumentPatches(doc,[
    {op:'set',path:['items',target('b'),'count'],value:4},
    {op:'insert',path:['items',target('c')],beforeId:'b',value:{uid:'c',count:2}},
    {op:'remove',path:['items',target('a')]},
    {op:'order',path:['items'],idField:'uid',value:['b','c']},
  ])
  assert.deepEqual(result.items,[{uid:'b',count:4},{uid:'c',count:2}])
  assert.throws(()=>applyDocumentPatches(result,[{op:'remove',path:['items',target('a')]}]))
  assert.throws(()=>applyDocumentPatches(result,[{op:'set',path:['__proto__'],value:1}]))
})

test('RED scenarios use a fresh local catalogue and effective Go stats',()=>{
  const items=redFixture()
  const core=JSON.parse(readFileSync(join(root,'../internal/cyberpunkred/core.json')))
  assert.equal(items.length,core.items.length)
  assert.equal(new Set(items.map(i=>i.id)).size,items.length)
  const rows=new Map(items.map(item=>[item.data.red_key,item]))
  assert.equal(rows.size,items.length)
  for(const item of core.items){
    const row=rows.get(item.key)
    assert.ok(row.typeId && row.name===item.name && row.data.red_revision===core.revision)
    assert.deepEqual(row.data.facts,item.facts)
    assert.equal(row.iconImageUrl,null)
    assert.equal(row.coverImageUrl,null)
  }
  const armor=items.find(i=>i.data.red_kind==='armor' && i.data.facts.penalty>0)
  assert.ok(armor)
  const stats={INT:6,REF:6,DEX:6,TECH:6,COOL:6,WILL:6,LUCK:6,MOVE:6,BODY:6,EMP:6}
  const values={stats,humanity:{current:39},health:{current:30},cyberware:{},
    inventory:{entries:[{key:armor.data.red_key,equipped:true}]}}
  const adjusted=6-armor.data.facts.penalty
  assert.deepEqual(projectedRedStats(values,items),{...stats,EMP:3,REF:adjusted,DEX:adjusted,MOVE:adjusted})
  armor.data.facts.penalty=0
  assert.deepEqual(projectedRedStats(values,redFixture()),{...stats,EMP:3,REF:adjusted,DEX:adjusted,MOVE:adjusted})
})
