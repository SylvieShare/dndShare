import {test} from 'node:test'
import assert from 'node:assert/strict'
import {spawnSync} from 'node:child_process'
import {fileURLToPath} from 'node:url'

const script=fileURLToPath(new URL('./smoke.mjs',import.meta.url))
for(const [name,args,reason] of [
  ['split PowerShell flag',['--dev','--signed-in',...'--red-flow'],/Split smoke option/],
  ['double reload requires a lost receipt',['--portrait-double-reload'],/Expected --portrait-interrupted/],
  ['missing reference scenario',['--reference-race'],/Expected --world-reference/],
  ['unselected portrait',['--portrait-interrupted'],/Expected --portrait-edit/],
  ['missing signed-in profile',['--dev','--appearance-edit'],/Expected --signed-in/],
  ['ambiguous personality case',['--dev','--signed-in','--portrait-edit','--appearance-edit'],/one personality scenario/],
  ['missing recovery profile',['--prior-red-roll'],/Expected --dev --signed-in --recovery/],
]){
  test('reject '+name+' before starting a browser',()=>{
    const result=spawnSync(process.execPath,[script,...args],{encoding:'utf8',timeout:12000,windowsHide:true})
    assert.equal(result.status,1)
    assert.match(result.stderr,reason)
  })
}
