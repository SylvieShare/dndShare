import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {redBasket,redShopTypes} from './red-build-review.mjs'
import {redFixture} from './red-fixture.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const matrix=JSON.parse(readFileSync(new URL('../rules/build/test-red/finish-matrix.json',import.meta.url)))
const {draft}=matrix.find(r=>r.draft.role==='solo'&&r.draft.method==='complete')
const seed=Buffer.from(JSON.stringify({...draft,step:5,cart:redBasket})).toString('base64')
const api=fixtureApi(true,{configure(data){
  data.user.gameContext={sourceId:3,sourceName:'Cyberpunk',version:'RED',sourceVersionId:4}
  redShopTypes(data)
}})
const server={requests:api.requests,handle(req,res){
  if(req.url==='/api/cyberpunk-red/catalogue'&&req.method==='GET'){
    res.writeHead(200,{'Content-Type':'application/json'})
    return res.end(JSON.stringify({items:redFixture()}))
  }
  return api.handle(req,res)
}}
await sheetFixture(server,'red-shop','red-shop','RedShopTest',['-e','seed',seed])
assert.ok(!api.requests.some(r=>/^(PUT|PATCH|POST|DELETE) \/chars?\b/.test(r)))
console.log('Android RED shop verified budgets, slots, foundation removal and draft repair')
