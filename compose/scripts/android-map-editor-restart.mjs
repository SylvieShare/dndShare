import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {join} from 'node:path'
import {fixtureApi} from './fixture-api.mjs'
import {applyDocumentPatches} from './fixture-patch.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

let map
const api=fixtureApi(true,{configure:data=>{map=data.map}})
const baseline=structuredClone(map)
const submissions=[]
let receipt
let connected=false
const backend={requests:api.requests,async handle(req,res){
  if(req.method!=='PATCH' || req.url!=='/api/maps/library')return api.handle(req,res)
  api.requests.push('PATCH /maps/library')
  req.setEncoding('utf8')
  let content=''
  for await(const part of req)content+=part
  const packet=JSON.parse(content)
  submissions.push(packet)
  if(receipt){
    assert.deepEqual(packet,submissions[0],'The restarted app must send exactly the approved packet')
    if(connected)return res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify(receipt))
    return res.destroy()
  }
  assert.equal(packet.baseVersion,baseline.revision)
  assert.match(packet.mutationId,/^[0-9a-f-]{36}$/)
  Object.assign(map,applyDocumentPatches(structuredClone(map),packet.patches))
  receipt={fromVersion:map.revision,version:++map.revision,mutationId:packet.mutationId,patches:packet.patches}
  res.destroy()
}}

const run=(api,phase)=>sheetFixture(api,'map-editor-'+phase,'map-editor-restart',
  'MapEditorRestartTest',['-e','phase',phase])
await run(backend,'queue')
assert.ok(submissions.length>=1)
const attemptedBeforeRestart=submissions.length
assert.equal(map.name,'Зал после перезапуска')
assert.equal(map.revision,baseline.revision+1)
assert.deepEqual(map.document,{...baseline.document,grid:{...baseline.document.grid,visible:false}})
await run(null,'offline')
assert.equal(submissions.length,attemptedBeforeRestart)
connected=true
await run(backend,'reconnect')
assert.equal(submissions.length,attemptedBeforeRestart+1)
assert.equal(map.revision,baseline.revision+1)

const output=process.argv[3]
const pids=['queue','offline','reconnect'].map(phase=>{
  const log=readFileSync(join(output,'sheet-map-editor-'+phase+'.log'),'utf8')
  const pid=log.match(/mapEditorPid=(\d+)/)
  assert.ok(pid,'Missing instrumented app PID for '+phase)
  return pid[1]
})
assert.equal(new Set(pids).size,3,'Each phase must run after a process restart')
console.log('Verified Android map draft, offline reopen and one revision after replaying the lost reply')
