import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {chromium} from 'playwright'
import {profileRecords} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
assert.match(hero,/^[0-9a-f-]{36}$/)
const output=join(process.env.DND_COMPOSE_OUTPUT,'party')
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
  const created=await master.request.post(sessions,{data:{name:'Маяк',description:'Сверка',systemId:1,sourceVersionId:1}})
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
    await page.goto(origin+'/char/'+hero+'?tab=personality'+(gm?'&session='+uuid:''),{waitUntil:'domcontentloaded'})
    await connected
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2200)
    await shot(page,gm?'master':'owner')
  }
  await Promise.all([open(owner,false),open(master,true)])
  assert.ok(!(await profileRecords(master)).keys.some(key=>key.endsWith(':sheet:'+hero)))
  async function edit(page,other,value,version,gm){
    await tap(page,92,gm?312:276)
    await shot(page,gm?'master-edit':'owner-edit')
    await tap(page,90,807)
    await page.keyboard.press('Control+KeyA')
    await page.keyboard.insertText(value)
    await page.waitForTimeout(450)
    const sent=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:12000})
    const update=other.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:15000})
    await tap(page,315,886)
    const [result,remote]=await Promise.all([sent,update])
    assert.equal(result.status(),200)
    const body=result.request().postDataJSON()
    assert.equal(body.baseVersion,version)
    const doc=await remote.json()
    assert.equal(doc.data.values.person_origin,value)
    assert.equal(doc.version,version+1)
    await other.waitForTimeout(1200)
    await shot(other,gm?'owner-updated':'master-updated')
    const field=(view,masterMode)=>view.screenshot({clip:{x:28,y:280+(masterMode?36:0),width:149,height:24}})
    assert.ok((await field(page,gm)).equals(await field(other,!gm)),'Owner and master show different values')
    return body
  }
  const initial=await (await owner.request.get(actor)).json()
  await edit(owner,master,'Следопыт',initial.version,false)
  const command=await edit(master,owner,'Проводник',initial.version+1,true)
  assert.ok(!(await profileRecords(master)).keys.some(key=>key.endsWith(':sheet:'+hero)))
  assert.deepEqual(errors,[])
  const writes=requests.filter(r=>r.includes(' PATCH '))
  assert.deepEqual(writes,['owner 200 PATCH /api/char/'+hero+'/data','guest 200 PATCH /api/char/'+hero+'/data'])
  await tap(master,92,312)
  await tap(master,90,807)
  await master.keyboard.press('Control+KeyA')
  await master.keyboard.insertText('Не отправлять после выхода')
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
  assert.equal((await (await owner.request.get(actor)).json()).data.values.person_origin,'Проводник')
  assert.deepEqual(errors,['owner 403 /api/sessions/'+uuid])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
