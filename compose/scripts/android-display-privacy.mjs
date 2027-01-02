import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(false)
const root='/api/public/sessions/DEMO/'
let mode='material',visible=true,revision=1
const opened=Promise.withResolvers(),pending=Promise.withResolvers(),hidden=Promise.withResolvers()
const release=Promise.withResolvers()
const returning=Promise.withResolvers(),renewed=Promise.withResolvers()
const pendingMap=Promise.withResolvers(),renewedMap=Promise.withResolvers()
let hold=false
let mapVisible=true,holdMap=false
const publicMap={id:'table-map',document:{version:2,kind:'tiles',width:12,height:8,grid:{visible:true},tiles:[],objects:[]},
  state:{fog:false,tokens:[{id:'runner',kind:'marker',name:'Дозорный',x:6,y:4,color:'#48dd87',size:2}]}}
const steps=[]
const fixture={requests:api.requests,async handle(req,res){
  if(req.url.startsWith('/api/test-display/')){
    const step=req.url.split('/').pop()
    steps.push(step)
    if(step==='ready')await opened.promise
    if(step==='hold')hold=true
    if(step==='pending')await returning.promise
    if(step==='renew'){hold=false;renewed.resolve()}
    if(step==='combat'){mode='combat';revision++;await pending.promise}
    if(step==='blackout'){visible=false;revision++;await hidden.promise}
    if(step==='release')release.resolve()
    if(step==='reveal'){mode='material';visible=true;revision++}
    if(step==='hold-map'){holdMap=true;mapVisible=false}
    if(step==='map-pending')await pendingMap.promise
    if(step==='confirm-map-blackout'){holdMap=false;renewedMap.resolve()}
    if(step==='reveal-map')mapVisible=true
    return res.writeHead(204).end()
  }
  if(req.url===root+'presentation'){
    if(hold){
      returning.resolve()
      await renewed.promise
      if(res.destroyed)return
    }
    const state={mode,visible,revision,timers:[],transition:'cut',displayScale:100}
    if(mode==='material'&&visible)state.material={id:1,kind:'note',noteStyle:'letter',content:'Письмо'}
    res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify(state))
    if(!visible)hidden.resolve()
    opened.resolve()
    return
  }
  if(req.url===root+'encounter'){
    pending.resolve()
    await release.promise
    if(!res.destroyed)res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify({active:true,round:1,combatants:[],graveyard:[]}))
    return
  }
  if(req.url===root+'map'){
    if(holdMap){
      pendingMap.resolve()
      await renewedMap.promise
      if(res.destroyed)return
    }
    return res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify({
      display:{visible:mapVisible,mapId:publicMap.id,camera:{fit:false,x:6,y:4,cellPixels:40}},
      map:mapVisible?publicMap:null,
    }))
  }
  if(req.url===root+'map-models')return res.writeHead(200,{'Content-Type':'application/json'}).end('[]')
  return api.handle(req,res)
}}
try{
  await sheetFixture(fixture,'privacy','display-privacy','DisplayPrivacyTest#blackoutOvertakesPendingCombat')
  await sheetFixture(fixture,'map-privacy','display-privacy','DisplayPrivacyTest#mapNeedsFreshProjectionAfterReturn')
  assert.deepEqual(steps,['ready','hold','pending','renew','combat','blackout','release','reveal',
    'hold-map','map-pending','confirm-map-blackout','reveal-map'])
  assert.ok(!api.requests.some(r=>r.includes('/sessions/table')||r.includes('/char/')))
  console.log('Android map and letter need fresh permission on return. Verified blackout and explicitly restored presentation.')
}finally{
  for(const signal of [opened,pending,hidden,release,returning,renewed,pendingMap,renewedMap])signal.resolve()
}
