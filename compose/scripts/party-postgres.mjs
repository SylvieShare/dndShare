import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {chromium} from 'playwright'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero,kind]=process.argv.slice(2)
const red=kind==='red',vampire=kind==='v20'
const edition=red?3:vampire?2:1
const fieldPath=red?['values','identity','handle']:['values',vampire?'char_name':'person_origin']
const valueOf=doc=>fieldPath.reduce((value,key)=>value[key],doc.data)
assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
assert.match(hero,/^[0-9a-f-]{36}$/)
const output=join(process.env.DND_COMPOSE_OUTPUT,'party-'+kind)
mkdirSync(output,{recursive:true})
const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM||undefined,
  args:['--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1']})
const errors=[],requests=[]
const actor=origin+'/api/char/'+hero
const sessions=origin+'/api/sessions'
async function login(name){
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers:'block'})
  const result=await context.request.post(origin+'/api/user/auth',{data:{login:'release-'+name,password:'local-'+name+'-pass'}})
  assert.equal((await result.json()).auth,true)
  const page=await context.newPage()
  page.on('pageerror',err=>errors.push(err.message))
  page.on('response',response=>{
    const url=new URL(response.url())
    if(url.pathname.startsWith('/api/'))requests.push(name+' '+response.status()+' '+response.request().method()+' '+url.pathname)
    if(response.status()>=400)errors.push(name+' '+response.status()+' '+url.pathname)
  })
  return page
}
const shot=(page,name)=>page.screenshot({path:join(output,name+'.png')})
const tap=async(page,x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(650)}
try{
  const owner=await login('owner'),master=await login('guest')
  const chars=await (await owner.request.get(origin+'/api/chars')).json()
  const character=chars.chars.find(c=>c.uuid===hero)
  assert.ok(character?.id)
  assert.equal((await master.request.get(actor)).status(),401)
  const created=await master.request.post(sessions,{data:{name:'Маяк',description:'Сверка',systemId:edition,sourceVersionId:edition}})
  assert.equal(created.status(),200)
  const {uuid}=await created.json()
  assert.match(uuid,/^[0-9a-f-]{36}$/)
  const room=sessions+'/'+uuid
  const joined=await owner.request.post(room+'/join',{data:{charId:character.id,replaceExisting:false}})
  assert.equal(joined.status(),204)
  const session=await (await master.request.get(room)).json()
  assert.equal(session.myRole,'gm')
  assert.ok(session.participants.some(c=>c.charUuid===hero&&c.canOpenSheet))
  const player=await (await owner.request.get(room)).json()
  assert.equal(player.myRole,'player')
  assert.equal(player.myCharUuid,hero)
  async function open(page,gm){
    const connected=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:22000})
    await page.goto(origin+'/char/'+hero+'?tab='+(vampire?'base':'personality')+(gm?'&session='+uuid:''),{waitUntil:'domcontentloaded'})
    await connected
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2200)
    await shot(page,gm?'master':'owner')
  }
  await Promise.all([open(owner,false),open(master,true)])
  assert.ok(!(await profileRecords(master)).keys.some(key=>key.endsWith(':sheet:'+hero)))
  async function draft(page,value,gm){
    const offset=gm?36:0
    if(red)await tap(page,103,220+offset)
    else if(vampire){
      await tap(page,95,184+offset)
      await tap(page,121,448)
    }else{
      await tap(page,92,276+offset)
      await tap(page,90,807)
    }
    await page.keyboard.press('Control+KeyA')
    await page.keyboard.insertText(value)
    await page.waitForTimeout(450)
  }
  const field=(view,masterMode)=>view.screenshot({clip:kind==='dnd'
    ?{x:28,y:280+(masterMode?36:0),width:149,height:24}
    :{x:122,y:14+(masterMode?36:0),width:145,height:29}})
  async function edit(page,other,value,version,gm){
    const previous=await field(other,!gm)
    await draft(page,value,gm)
    await shot(page,gm?'master-edit':'owner-edit')
    const sent=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:12000})
    const update=other.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:15000}).catch(error=>error)
    if(red)await tap(page,69,281+(gm?36:0))
    else if(vampire)await tap(page,280,519)
    else await tap(page,315,886)
    const result=await sent
    assert.equal(result.status(),200, result.ok()?undefined:await result.text())
    const remote=await update
    if(remote instanceof Error)throw remote
    const body=result.request().postDataJSON()
    assert.equal(body.baseVersion,version)
    const doc=await remote.json()
    assert.deepEqual(body.patches[0].path,fieldPath)
    assert.equal(valueOf(doc),value)
    assert.equal(doc.version,version+1)
    await other.waitForTimeout(1200)
    await shot(other,gm?'owner-updated':'master-updated')
    const updated=await field(other,!gm)
    assert.ok(!previous.equals(updated),'Remote field did not change')
    assert.ok((await field(page,gm)).equals(updated),'Owner and master show different values')
    return body
  }
  const initial=await (await owner.request.get(actor)).json()
  assert.equal(initial.templateName,red?'CYBERPUNK_RED':vampire?'VTM20':'DND5')
  assert.equal(initial.sourceVersionId,edition)
  await edit(owner,master,'Следопыт',initial.version,false)
  const command=await edit(master,owner,'Проводник',initial.version+1,true)
  assert.ok(!(await profileRecords(master)).keys.some(key=>key.endsWith(':sheet:'+hero)))
  assert.deepEqual(errors,[])
  const writes=requests.filter(r=>r.includes(' PATCH '))
  assert.deepEqual(writes,['owner 200 PATCH /api/char/'+hero+'/data','guest 200 PATCH /api/char/'+hero+'/data'])
  await draft(master,'Не отправлять после выхода',true)
  await shot(master,'draft-before-leave')
  const denied=owner.waitForResponse(r=>r.url()===room && r.status()===403,{timeout:10000})
  const beforeRevocation=await master.screenshot({clip:{x:16,y:42,width:350,height:170}})
  const left=await owner.request.delete(room+'/leave')
  assert.equal(left.status(),204)
  await denied
  await master.waitForTimeout(1800)
  await shot(master,'revoked')
  assert.ok(!beforeRevocation.equals(await master.screenshot({clip:{x:16,y:42,width:350,height:170}})))
  assert.ok(!(await profileRecords(master)).keys.some(key=>key.endsWith(':sheet:'+hero)))
  const list=master.waitForResponse(r=>r.url()===sessions && r.ok(),{timeout:10000})
  await tap(master,305,159)
  await list
  assert.equal(new URL(master.url()).hash,'#/sessions')
  await shot(master,'sessions-after-revocation')
  assert.deepEqual(requests.filter(r=>r.includes(' PATCH ')),writes)
  assert.equal((await master.request.get(actor)).status(),401)
  assert.equal((await master.request.patch(actor+'/data',{data:command})).status(),401)
  assert.equal((await (await owner.request.get(actor)).json()).version,initial.version+2)
  assert.equal(valueOf(await (await owner.request.get(actor)).json()),'Проводник')
  assert.deepEqual(errors,['owner 403 /api/sessions/'+uuid])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
