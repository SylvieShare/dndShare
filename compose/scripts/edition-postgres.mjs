import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {databaseBrowser,json} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
const output=join(process.env.DND_COMPOSE_OUTPUT,'edition')
mkdirSync(output,{recursive:true})
const {browser,newContext}=await databaseBrowser(origin,'edition')
const writes=[],errors=[]
const endpoint=origin+'/api/account/game-context'
const actor=origin+'/api/char/'+hero
const caption={x:51,y:132,width:156,height:29}
const shot=(tab,label)=>tab.screenshot({path:join(output,label+'.png')})
async function signIn(){
  const profile=await newContext('allow')
  const session=await json(await profile.request.post(origin+'/api/user/auth',
    {data:{login:'release-owner',password:'local-owner-pass'}}))
  assert.ok(session.auth)
  const tab=await profile.newPage()
  await tab.setViewportSize({width:1280,height:940})
  tab.on('pageerror',error=>errors.push(error.message))
  tab.on('request',req=>{
    if(req.url()===endpoint && req.method()==='PUT')writes.push(req.postDataJSON().sourceVersionId)
  })
  return tab
}

async function start(tab,edition){
  const read=tab.waitForResponse(r=>r.url()===origin+'/api/user/checkAuth' && r.ok())
  const cards=tab.waitForResponse(r=>r.url()===origin+'/api/chars' && r.ok())
  await tab.goto(origin+'/chars')
  assert.equal((await (await read).json()).user.gameContext.sourceVersionId,edition)
  await cards
  await tab.waitForSelector('#dnd-loading',{state:'detached'})
  await tab.waitForTimeout(1400)
  assert.equal((await profileRecords(tab)).profile.user.gameContext.sourceVersionId,edition)
}

async function choose(tab,id,y){
  await tab.mouse.click(100,164)
  await tab.waitForTimeout(650)
  await shot(tab,'picker-'+id)
  const [response]=await Promise.all([tab.waitForResponse(endpoint,{timeout:8500}),tab.mouse.click(136,y)])
  assert.equal(response.status(),200)
  const edition=(await response.json()).gameContext
  assert.equal(edition.sourceVersionId,id)
  for(let n=0;n<80 && (await profileRecords(tab)).profile.user.gameContext.sourceVersionId!==id;n++)
    await tab.waitForTimeout(100)
  assert.deepEqual((await profileRecords(tab)).profile.user.gameContext,edition)
  await tab.waitForTimeout(700)
  await shot(tab,'selected-'+id)
}

try{
  const a=await signIn(),b=await signIn()
  const original=await json(await a.request.get(actor))
  await start(a,1)
  await start(b,1)
  const classic=await b.screenshot({clip:caption})
  await choose(a,2,358)
  assert.equal((await profileRecords(b)).profile.user.gameContext.sourceVersionId,1)
  await start(b,2)
  const updated=await b.screenshot({clip:caption})
  assert.ok(!classic.equals(updated))
  assert.ok(updated.equals(await a.screenshot({clip:caption})))
  await choose(b,1,270)
  await start(a,1)
  assert.ok(classic.equals(await a.screenshot({clip:caption})))
  await choose(a,2,358)
  await start(b,2)
  assert.deepEqual(await json(await b.request.get(actor)),original)
  assert.deepEqual(writes,[2,1,2])
  assert.deepEqual(errors,[])
  console.log('Verified D&D and V20 in two independent stores and three commits, unchanged character')
}finally{
  await browser.close()
}
