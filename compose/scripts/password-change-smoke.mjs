import assert from 'node:assert/strict'
import {join} from 'node:path'
import {profileRecords} from './profile-boundary-smoke.mjs'

export async function passwordChangeSmoke(page,url,capture,output){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/'
  const {user}=await (await page.request.get(root+'user/checkAuth')).json()
  user.roles=[]
  const second=await page.context().browser().newContext({locale:'ru-RU',viewport:{width:390,height:915}})
  const peer=await second.newPage()
  const failures=[]
  peer.on('pageerror',err=>failures.push(err.message))
  let rotated=false,puts=0,revocations=0
  const auth=root+'user/checkAuth'
  await page.route(auth,route=>route.fulfill({json:{auth:true,user}}))
  await peer.route(auth,route=>{
    if(rotated)revocations++
    return route.fulfill({json:rotated?{auth:false}:{auth:true,user}})
  })
  await page.route(root+'account/password',route=>{
    const packet=route.request().postDataJSON()
    assert.equal(route.request().method(),'PUT')
    assert.deepEqual(Object.keys(packet).sort(),['currentPassword','newPassword'])
    assert.equal(packet.newPassword,'winter-rose')
    puts++
    if(packet.currentPassword==='bad-one')return route.fulfill({status:400,json:{}})
    assert.equal(packet.currentPassword,'old-one')
    rotated=true
    return route.fulfill({status:204})
  })
  try{
    await page.setViewportSize({width:412,height:915})
    await page.goto(url+'#/account')
    await Promise.all([page.reload(),peer.goto(url+'#/char/hero?tab=journal')])
    await Promise.all([page.waitForSelector('canvas'),peer.waitForSelector('canvas')])
    await capture('password-initial',2200)
    assert.equal((await profileRecords(peer)).profile.user.id,7)
    const fill=async(y,text)=>{
      await page.mouse.click(100,y)
      await page.waitForTimeout(220)
      await page.keyboard.press('Control+a')
      await page.keyboard.type(text,{delay:40})
      await page.waitForTimeout(300)
    }
    const save=async()=>{
      await page.mouse.click(115,586)
      await page.waitForTimeout(650)
    }
    await fill(370,'bad-one')
    await fill(448,'winter-rose')
    await fill(523,'winter')
    await save()
    assert.equal(puts,0)
    await capture('password-disagree')
    await fill(523,'winter-rose')
    await save()
    await capture('password-invalid')
    assert.equal(puts,1)
    assert.equal(rotated,false)
    await fill(370,'old-one')
    await save()
    await capture('password-updated')
    assert.equal(puts,2)
    assert.equal(rotated,true)
    const until=Date.now()+70000
    while(Date.now()<until && (await profileRecords(peer)).profile)await peer.waitForTimeout(300)
    assert.ok(revocations>0)
    await peer.waitForTimeout(1400)
    const revoked=await profileRecords(peer)
    assert.equal(revoked.profile,null)
    assert.ok(!revoked.keys.some(k=>k.startsWith('account:7:')))
    assert.equal((await profileRecords(page)).profile.user.id,7)
    await peer.screenshot({path:join(output,'password-peer-expired.png')})
    assert.ok(!peer.url().includes('hero'))
    assert.deepEqual(failures,[])
    console.log('Password changed once. The second ordinary account session was revoked without touching the sheet.')
  }finally{await second.close()}
}
