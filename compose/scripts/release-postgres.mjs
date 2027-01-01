import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {waitForShell} from '../../scripts/release/switch-engines.mjs'
import {databaseBrowser} from './postgres-session.mjs'
import {profileRecords,waitForSavedSheet} from './profile-boundary-smoke.mjs'

const [origin,hero]=process.argv.slice(2)
assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
assert.match(hero,/^[0-9a-f-]{36}$/)
const output=process.env.DND_COMPOSE_OUTPUT
assert.ok(output)
mkdirSync(output,{recursive:true})
const {browser,newContext}=await databaseBrowser(origin,'release')
const errors=[],requests=[]
const actor=origin+'/api/char/'+hero
try{
  const context=await newContext('allow')
  const page=await context.newPage()
  page.on('pageerror',err=>errors.push(err.message))
  page.on('response',response=>{
    const url=new URL(response.url())
    if(url.pathname.startsWith('/api/'))requests.push(response.status()+' '+response.request().method()+' '+url.pathname)
    if(response.status()>=400)errors.push(response.status()+' '+url.pathname)
  })
  const visit=async path=>{
    await page.goto(origin+path,{waitUntil:'domcontentloaded'})
    await page.waitForSelector('canvas',{timeout:20000})
    await page.waitForSelector('#dnd-loading',{state:'detached'})
    await page.waitForTimeout(1700)
  }
  // Wait for the editable origin field, including its pencil. The rendered
  // loading placeholders also have a canvas and the correct selected tab.
  async function waitForOrigin(offset=0){
    for(let i=0;i<60;i++){
      const clip={x:170,y:256+offset,width:21,height:20}
      const png=await page.screenshot({clip})
      const ready=await page.evaluate(async data=>{
        const icon=new Image()
        icon.src='data:image/png;base64,'+data
        await icon.decode()
        const ctx=document.createElement('canvas').getContext('2d')
        ctx.drawImage(icon,0,0)
        const pixels=ctx.getImageData(0,0,icon.width,icon.height).data
        let ink=0
        for(let j=0;j<pixels.length;j+=4)if(pixels[j+2]>95)ink++
        return ink>12
      },png.toString('base64'))
      if(ready)return
      await page.waitForTimeout(140)
    }
    throw Error('Character origin editor did not appear')
  }
  const shot=async name=>page.screenshot({path:join(output,name+'.png')})
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:60});await page.waitForTimeout(620)}
  await visit('/')
  await shot('guest-start')
  async function login(name){
    await tap(32,34)
    await shot(name+'-menu')
    await tap(75,843)
    await shot(name+'-auth')
    await tap(72,677)
    await page.keyboard.type('release-'+name,{delay:45})
    await tap(78,747)
    await page.keyboard.type('local-'+name+'-pass',{delay:45})
    const auth=page.waitForResponse(r=>r.url()===origin+'/api/user/auth',{timeout:8500})
    await tap(333,884)
    const response=await auth
    assert.equal((await response.json()).auth,true)
    const headers=await response.headerValues('set-cookie')
    assert.ok(headers.length>=2 && headers.every(value=>
      /;\s*HttpOnly(?:;|$)/i.test(value) && /;\s*SameSite=Lax(?:;|$)/i.test(value)))
    assert.equal(await page.evaluate(()=>document.cookie.length),0)
    await page.waitForTimeout(1200)
    await shot(name)
    assert.equal((await (await context.request.get(origin+'/api/user/checkAuth')).json()).user.login,'release-'+name)
  }
  await login('owner')
  const bundle=await page.evaluate(()=>new URL(document.baseURI).pathname.slice(1,-1))
  assert.match(bundle,/^static\/compose-[a-f0-9]{24}$/)
  await waitForShell(page,'active',bundle)
  const owner=(await profileRecords(page)).profile.user.id
  const initial=await (await context.request.get(actor)).json()
  assert.equal(initial.userId,owner)
  const cookies=await context.cookies(origin)
  assert.ok(cookies.length>=2 && cookies.every(cookie=>cookie.httpOnly))
  // Windows Playwright WebKit reports None even for a synthetic Lax cookie.
  // Check the actual server attributes above on every engine.
  if(browser.browserType().name()!=='webkit')assert.ok(cookies.every(cookie=>cookie.sameSite==='Lax'))
  assert.equal(initial.publicVisible,false)
  await visit('/char/'+hero+'?tab=personality')
  await waitForOrigin()
  await shot('personality')
  await tap(94,276)
  await shot('editor')
  await tap(95,810)
  await page.keyboard.insertText('Моряк')
  const saved=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data',{timeout:9500})
  await tap(318,886)
  const reply=await saved
  assert.ok(reply.ok())
  const packet=reply.request().postDataJSON()
  assert.equal(packet.baseVersion,initial.version)
  assert.equal(packet.patches.length,1)
  assert.deepEqual(packet.patches[0].path,['values','person_origin'])
  assert.equal(packet.patches[0].value,'Моряк')
  await waitForSavedSheet(page,owner,hero,initial.version+1,0)
  const replay=await context.request.patch(actor+'/data',{data:packet})
  assert.equal(replay.status(),200)
  assert.deepEqual(await replay.json(),await reply.json())
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1500)
  await waitForOrigin()
  await shot('saved')
  const fresh=await (await context.request.get(actor)).json()
  assert.equal(fresh.data.values.person_origin,'Моряк')
  assert.equal(fresh.version,initial.version+1)
  assert.equal(requests.filter(r=>r.includes('PATCH ')).length,1)
  assert.ok((await profileRecords(page)).keys.some(key=>key==='account:'+owner+':sheet:'+hero))
  await context.setOffline(true)
  await tap(96,275)
  await tap(96,810)
  await page.keyboard.press('Control+KeyA')
  await page.keyboard.insertText('Навигатор')
  await shot('offline-editor')
  await tap(318,886)
  await page.waitForTimeout(1400)
  await waitForSavedSheet(page,owner,hero,fresh.version,1)
  await shot('offline-change')
  const field=y=>page.screenshot({clip:{x:28,y,width:149,height:24}})
  const edited=await field(280)
  await page.reload()
  await page.waitForSelector('canvas',{timeout:15000})
  await page.waitForTimeout(2100)
  await waitForOrigin(48)
  await shot('offline-reload')
  assert.ok(edited.equals(await field(328)),'Offline reload changed the displayed character field')
  const sync=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data'&&r.ok(),{timeout:18000})
  await context.setOffline(false)
  await page.reload()
  const sent=(await sync).request().postDataJSON()
  assert.equal(sent.baseVersion,fresh.version)
  assert.deepEqual(sent.patches.map(p=>[p.path,p.value]),[[['values','person_origin'],'Навигатор']])
  await page.waitForTimeout(1700)
  await shot('synchronized')
  const final=await (await context.request.get(actor)).json()
  assert.equal(final.data.values.person_origin,'Навигатор')
  assert.equal(final.version,initial.version+2)
  await visit('/account')
  await shot('account')
  await tap(351,110)
  await tap(203,270)
  await shot('logout')
  const logout=page.waitForResponse(r=>r.url()===origin+'/api/user/logout'&&r.ok(),{timeout:8000})
  await tap(292,527)
  await logout
  await page.waitForTimeout(1400)
  assert.equal((await (await context.request.get(origin+'/api/user/checkAuth')).json()).auth,false)
  const signedOut=await profileRecords(page)
  assert.equal(signedOut.profile,null)
  assert.ok(!signedOut.keys.some(key=>key.startsWith('account:'+owner+':')))
  await login('guest')
  const guest=await profileRecords(page)
  assert.notEqual(guest.profile.user.id,owner)
  assert.ok(!guest.keys.some(key=>key.startsWith('account:'+owner+':')))
  assert.equal((await context.request.get(actor)).status(),401)
  assert.equal((await context.request.patch(actor+'/data',{data:packet})).status(),401)
  assert.deepEqual((await (await context.request.get(origin+'/api/chars')).json()).chars,[])
  await visit('/char/'+hero+'?tab=personality')
  await shot('denied')
  assert.equal((await profileRecords(page)).profile.user.id,guest.profile.user.id)
  assert.ok(!(await profileRecords(page)).keys.some(key=>key.endsWith(':sheet:'+hero)))
  assert.deepEqual(errors,['401 /api/char/'+hero])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
