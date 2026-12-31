import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(true)
let reads=0
const fixture={requests:api.requests,async handle(req,res){
  if(req.url==='/api/sessions/table/scenes/11/block-graph'){
    reads++
    res.writeHead(404,{'Content-Type':'application/json'}).end('{}')
    return
  }
  if(reads && req.url==='/api/sessions/table/chapters/1/scene-graph'){
    api.requests.push(req.method+' '+req.url.slice(4))
    res.writeHead(200,{'Content-Type':'application/json'}).end('{"scenes":[],"edges":[]}')
    return
  }
  return api.handle(req,res)
}}
for(const phase of ['deleted','reopen']){
  const start=fixture.requests.length
  await sheetFixture(fixture,'story-'+phase,'story-recovery','StoryRecoveryTest',['-e','phase',phase])
  assert.equal(reads,1)
  assert.ok(fixture.requests.slice(start).includes('GET /sessions/table/chapters/1/scene-graph'))
  assert.ok(!fixture.requests.some(r=>r.startsWith('PATCH /sessions/table')))
  console.log('Story recovery',phase,'stayed on parent chapter')
}
