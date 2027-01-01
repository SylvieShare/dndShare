import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const event={id:48,sessionOwnerUserId:7,actorName:'Аврора',type:'item_transfer',
  action:'Передача: Мел',createdAt:'2026-12-20T08:30:00Z',
  data:{status:'pending',purpose:'transfer',recipientName:'Мирра',count:3,source:{name:'Мел',itemId:906}}}
const api=fixtureApi(true,{chronicle:[event],configure(data){
  data.items.push({id:906, typeId:2, name:'Мел', data:{desc:'Оставляет заметную метку на камне.'}})
}})
const path='/api/sessions/table/events'
const calls=[]
await sheetFixture({requests:api.requests,handle(req,res){
  if(req.url!==path+'/48/approve'&&req.url!==path+'?after=48&limit=1')return api.handle(req,res)
  calls.push(req.method+' '+req.url)
  const approve=req.method==='POST'
  res.writeHead(approve?409:200,{'Content-Type':'application/json'})
  res.end(JSON.stringify(approve?{}:{events:[],updates:[{...event,data:{...event.data,status:'rejected'}}]}))
}},'transfer-race','transfer-race','TransferRaceTest')
assert.ok(api.requests.includes('GET /items/by-ids'))
assert.deepEqual(calls,['POST '+path+'/48/approve','GET '+path+'?after=48&limit=1'])
console.log('Android reconciled the rejected transfer without a live update or second POST')
