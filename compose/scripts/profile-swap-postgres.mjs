import assert from 'node:assert/strict'
import {join} from 'node:path'
import {mkdirSync} from 'node:fs'
import {databaseBrowser,json} from './postgres-session.mjs'
import {profileRecords,waitForSavedSheet} from './profile-boundary-smoke.mjs'
import {waitForVampireTabs} from './vampire-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,newContext}=await databaseBrowser(origin,'profile-swap')
const timer=process.env.DND_TEST_PROFILE_RECOVERY==='timer'
const out=join(process.env.DND_COMPOSE_OUTPUT,timer?'profile-timer':'profile-swap')
mkdirSync(out,{recursive:true})
const actor=origin+'/api/char/'+hero
const requests=[],writes=[],errors=[],diagnostics=[]
try {
  const context=await newContext('allow')
  let phase='open'
  const first=await context.newPage(),second=await context.newPage()
  if(timer)await first.addInitScript(()=>{
    window.addEventListener('online',event=>event.stopImmediatePropagation(),true)
  })
  for (const tab of [first,second]) {
    const location=()=>({tab:tab===first?'first':'second',phase,url:tab.url(),requests:requests.length})
    const trace=message=>{
      diagnostics.push({...location(),message:message.slice(0,320)})
      if(diagnostics.length>24)diagnostics.shift()
    }
    tab.on('pageerror',err=>errors.push({...location(),message:err.message,stack:err.stack}))
    tab.on('console',message=>{
      if(message.type()==='error')trace(message.text())
    })
    tab.on('requestfailed',req=>trace(new URL(req.url()).pathname+' '+req.failure()?.errorText))
    tab.on('request',req=>{
      const path=new URL(req.url()).pathname
      if(path.startsWith('/api/'))requests.push(req.method()+' '+path)
      if(req.method()==='PATCH')writes.push({url:req.url(),body:req.postDataJSON()})
    })
  }
  async function signIn(tab,role){
    const auth=await json(await tab.request.post(origin+'/api/user/auth',
      {data:{login:'release-'+role,password:'local-'+role+'-pass'}}))
    assert.ok(auth.auth)
    return (await json(await tab.request.get(origin+'/api/user/checkAuth'))).user.id
  }
  async function visit(tab,path){
    await tab.goto(origin+path,{waitUntil:'domcontentloaded'})
    await tab.waitForSelector('canvas',{timeout:20000})
    await tab.waitForSelector('#dnd-loading',{state:'detached'})
  }
  async function expectProfile(tab,check) {
    for(let n=0;n<100;n++){
      const state=await profileRecords(tab)
      if(check(state))return state
      await tab.waitForTimeout(150)
    }
    assert.fail('Unexpected profile keys: '+(await profileRecords(tab)).keys.join(','))
  }
  const shot=(tab,label)=>tab.screenshot({path:join(out,label+'.png')})
  const owner=await signIn(first,'owner')
  const original=await json(await first.request.get(actor))
  const path='/char/'+hero
  await visit(first,path)
  await waitForVampireTabs(first,0,true)
  await waitForSavedSheet(first,owner,hero,original.version,0)
  await first.waitForFunction(()=>navigator.serviceWorker.controller!==null)
  phase='disconnect'
  await context.setOffline(true)
  phase='offline reload'
  await first.reload()
  await first.waitForSelector('canvas')
  await waitForVampireTabs(first,48,true)
  phase='offline edit'
  await shot(first,'offline')
  await first.mouse.click(282,547,{delay:75})
  const oldCard=()=>first.screenshot({clip:{x:12,y:52,width:350,height:168}})
  const local=await waitForSavedSheet(first,owner,hero,original.version,1)
  assert.equal(local.draft.sending,null)
  const edit=local.draft.edits[0]
  assert.equal(edit.patches[0].value[0],'bashing')
  await shot(first,'wound')
  const privateCard=await oldCard()
  // An independent sign-in changes the cookie shared by both tabs. The first
  // document still has the old account cached and cannot contact the server.
  const guest=await signIn(second,'guest')
  assert.notEqual(guest,owner)
  assert.equal((await profileRecords(first)).profile.user.id,owner)
  assert.deepEqual(writes,[])
  const mark=requests.length
  const vault='sealed-work:v1:'+owner
  const prefix='account:'+owner+':'
  const started=Date.now()
  phase='reconnect'
  await context.setOffline(false)
  if(timer){
    // No second application is running. The stale tab must itself check the changed cookie before delivery.
    await expectProfile(first,s=>s.profile?.user.id===guest && s.keys.includes(vault) &&
      !s.keys.some(k=>k.startsWith(prefix)))
    assert.equal(requests[mark],'GET /api/user/checkAuth')
    assert.deepEqual(writes,[])
    console.log('Isolated previous owner after',Date.now()-started,'ms without an online event')
    await shot(first,'timer-verified')
  }
  phase='second tab'
  await visit(second,'/chars')
  await expectProfile(second,s=>s.profile?.user.id===guest && s.keys.includes(vault) &&
    !s.keys.some(k=>k.startsWith(prefix)))
  await first.waitForTimeout(1500)
  await shot(first,'old-tab')
  assert.ok(!privateCard.equals(await oldCard()),'the old tab still shows the private sheet')
  await shot(second,'guest')
  assert.ok(requests.slice(mark).includes('GET /api/user/checkAuth'))
  assert.deepEqual(writes,[])
  assert.equal((await second.request.get(actor)).status(),401)
  assert.deepEqual((await json(await second.request.get(origin+'/api/chars'))).chars,[])
  assert.ok(!(await profileRecords(second)).keys.some(k=>k.endsWith(':sheet:'+hero)))
  const panel=tab=>tab.screenshot({clip:{x:16,y:94,width:350,height:118}})
  const emptyList=await panel(second)
  if(first.url().includes('/chars'))assert.ok(emptyList.equals(await panel(first)),
    'the old tab must show the same empty character list, without a cache conflict')
  assert.ok(!first.url().includes(hero),'old private route remained in the address bar')
  // Reopen the same list in both tabs. Neither refresh may discard the other
  // account's protected draft or display a false conflict over equal cache rows.
  phase='both tabs'
  await Promise.all([visit(first,'/chars'),second.reload()])
  await second.waitForSelector('canvas')
  await first.waitForTimeout(1700)
  for(const tab of [first,second]){
    assert.ok(emptyList.equals(await panel(tab)),'simultaneous refresh changed the guest list')
    const guestState=await profileRecords(tab)
    assert.equal(guestState.profile.user.id,guest)
    assert.ok(guestState.keys.includes(vault))
    assert.ok(!guestState.keys.some(key=>key.startsWith(prefix)))
  }
  assert.deepEqual(writes,[])
  phase='owner return'
  await first.close()
  assert.equal(await signIn(second,'owner'),owner)
  assert.deepEqual(await json(await second.request.get(actor)),original)
  const sent=second.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:18000})
  await second.reload()
  assert.ok((await sent).ok())
  const restored=await waitForSavedSheet(second,owner,hero,original.version+1,0)
  assert.equal(restored.queue?.length??0,0)
  const final=await json(await second.request.get(actor))
  assert.equal(final.data.values.health[0],'bashing')
  assert.equal(final.version,original.version+1)
  assert.equal(writes.length,1)
  assert.equal(writes[0].url,actor+'/data')
  assert.equal(writes[0].body.mutationId,edit.id)
  // The wire codec omits the optional collection keys on a scalar set.
  assert.deepEqual(writes[0].body.patches.map(p=>({idField:null,beforeId:null,...p})),edit.patches)
  assert.equal(writes[0].body.baseVersion,original.version)
  assert.ok(!(await profileRecords(second)).keys.includes(vault))
  await shot(second,'owner-restored')
  assert.deepEqual(errors,[])
} catch(e) {
  console.error(requests.slice(-18),errors,diagnostics)
  throw e
} finally { await browser.close() }
