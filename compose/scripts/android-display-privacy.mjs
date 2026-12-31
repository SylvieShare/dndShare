import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const api=fixtureApi(false)
const root='/api/public/sessions/DEMO/'
let mode='material',visible=true,revision=1
const opened=Promise.withResolvers(),pending=Promise.withResolvers(),hidden=Promise.withResolvers()
const release=Promise.withResolvers()
const returning=Promise.withResolvers(),renewed=Promise.withResolvers()
let hold=false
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
  return api.handle(req,res)
}}
try{
  await sheetFixture(fixture,'privacy','display-privacy','DisplayPrivacyTest#blackoutOvertakesPendingCombat')
  assert.deepEqual(steps,['ready','hold','pending','renew','combat','blackout','release','reveal'])
  assert.ok(!api.requests.some(r=>r.includes('/sessions/table')||r.includes('/char/')))
  console.log('Android letter hidden during combat load, blackout retained after late reply, explicit reveal verified')
}finally{
  for(const signal of [opened,pending,hidden,release,returning,renewed])signal.resolve()
}
