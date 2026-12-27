import assert from 'node:assert/strict'
import {test} from 'node:test'
import {execFileSync} from 'node:child_process'
import {mkdtempSync,readFileSync,readdirSync,rmSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import {fileURLToPath} from 'node:url'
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
