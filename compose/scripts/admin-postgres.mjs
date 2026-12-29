import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,actor}=await sessionFixture(origin,hero,'admin')
try {
  const page=await login('owner'),manager=await login('guest'),player=await login('peer')
  const users=origin+'/api/admin-panel/users',auth=origin+'/api/user/checkAuth'
  const {user}=await json(await page.request.get(auth))
  const roles=users+'/'+user.id+'/roles'
  const before=await json(await page.request.get(actor))
  const roster=await json(await manager.request.get(users))
  const target=roster.users.find(row=>row.login==='release-peer')
  const change=users+'/'+target.id+'/roles'
  assert.equal((await player.request.get(users)).status(),401)
  assert.equal((await player.request.post(change,{data:{role:'HANDBOOK_ADMIN'}})).status(),401)
  const ready=page.waitForResponse(r=>r.url()===users&&r.ok(),{timeout:15000})
  await page.goto(origin+'/admin?tab=users',{waitUntil:'domcontentloaded'})
  await ready
  await page.waitForTimeout(1700)
  await shot(page,'users')
  await tap(page,86,229)
  await shot(page,'expanded')
  await tap(page,321,350)
  await shot(page,'confirm')
  assert.ok((await manager.request.post(roles,{data:{role:'ERROR_REPORT_REVIEWER'}})).ok())
  assert.ok((await manager.request.delete(roles+'/ADMIN')).ok())
  assert.deepEqual((await json(await page.request.get(auth))).user.roles,['ERROR_REPORT_REVIEWER'])
  const marker=requests.length
  const rejected=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===roles,{timeout:6000})
  await tap(page,250,503)
  assert.equal((await rejected).status(),401)
  const reviewer=origin+'/#/admin?tab=error-reports'
  await page.waitForURL(reviewer,{timeout:8500})
  await page.waitForTimeout(1000)
  await shot(page,'reviewer')
  assert.ok(requests.slice(marker).includes('owner 200 GET /api/error-report-review/reports'))
  const limited=requests.length
  await page.goto(origin+'/#/admin?tab=logs')
  await page.waitForURL(reviewer,{timeout:5000})
  assert.ok(!requests.slice(limited).some(r=>r.includes('/admin-panel/')))
  assert.ok((await manager.request.delete(roles+'/ERROR_REPORT_REVIEWER')).ok())
  await page.waitForURL(origin+'/#/chars',{timeout:21000})
  await page.waitForTimeout(900)
  await shot(page,'revoked')
  const last=requests.length
  for(const tab of ['users','logs','jobs','error-reports','ui-kit']){
    await page.goto(origin+'/#/admin?tab='+tab)
    await page.waitForURL(origin+'/#/chars',{timeout:5000})
  }
  await page.reload({waitUntil:'domcontentloaded'})
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1500)
  const personal=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:10000})
  await page.goto(origin+'/#/char/'+hero)
  await personal
  await page.waitForTimeout(1500)
  await shot(page,'personal')
  assert.ok(!requests.slice(last).some(r=>/admin-panel|error-report-review|user\/logout/.test(r)))
  assert.equal(requests.filter(r=>r.includes(' POST /api/admin-panel/')).length,1)
  assert.deepEqual(await json(await page.request.get(actor)),before)
  const denied='owner 401 /api/admin-panel/users/'+user.id+'/roles'
  // A poll may observe the last revocation before the periodic role check.
  assert.deepEqual(errors.filter(e=>!/^owner (401|403) \/api\/error-report-review\/reports$/.test(e)),[denied])
} catch(error) {
  console.error(requests.slice(-18),errors)
  throw error
} finally { await browser.close() }
