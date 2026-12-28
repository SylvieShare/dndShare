import assert from 'node:assert/strict'

// Both identity and rights changes are synthetic. Never operate on a real account.
export async function adminAccessSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const api=url+'api/'
  const auth=api+'user/checkAuth'
  const inbox=api+'error-report-review/reports'
  const grant=api+'admin-panel/users/8/roles'
  const identity=await (await page.request.get(auth)).json()
  assert.ok(identity.user.roles.includes('ADMIN'))
  let roles=['ADMIN']
  await page.route(auth,route=>route.fulfill({json:{...identity,user:{...identity.user,roles}}}))
  let attempts=0
  await page.route(grant,route=>{
    assert.equal(route.request().method(),'POST')
    attempts++
    roles=['ERROR_REPORT_REVIEWER']
    return route.fulfill({status:401,json:{}})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/admin?tab=users')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('admin-access-users',1900)
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(420)
  }
  await tap(86,229)
  await tap(303,367)
  await capture('admin-access-prompt',420)
  const reviewer=page.waitForURL(url+'#/admin?tab=error-reports',{timeout:7500})
  await tap(252,502)
  await reviewer
  assert.equal(attempts,1)
  await capture('admin-access-reviewer')
  const marker=requests.length
  await page.goto(url+'#/admin?tab=logs')
  await page.waitForURL(url+'#/admin?tab=error-reports',{timeout:5000})
  assert.ok(!requests.slice(marker).some(r=>r.includes('/admin-panel/')))
  // Let any request cancelled by the redirect settle before denying the next poll.
  await page.waitForTimeout(1000)
  await page.route(inbox,route=>{
    roles=[]
    return route.fulfill({status:403,json:{}})
  },{times:1})
  await page.waitForFunction(()=>location.hash==='#/chars',null,{timeout:11000}).catch(async e=>{
    console.log(page.url(),roles,requests.slice(marker))
    await capture('admin-access-fail')
    throw e
  })
  await capture('admin-access-revoked')
  const after=requests.length
  for (const hash of ['admin?tab=users','admin?tab=error-reports','admin?tab=ui-kit']) {
    await page.goto(url+'#/'+hash)
    await page.waitForURL(url+'#/chars',{timeout:4000})
  }
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('admin-access-reloaded',1700)
  assert.ok(!requests.slice(after).some(r=>/admin-panel|error-report-review|user\/logout/.test(r)))
  assert.equal(attempts,1)
  // Reopen with admin access, then revoke it while a modal is idle.
  roles=['ADMIN']
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1400)
  await page.goto(url+'#/admin?tab=users')
  await page.waitForTimeout(1200)
  await tap(86,229)
  await tap(303,367)
  await capture('admin-access-idle-prompt')
  roles=[]
  await page.waitForFunction(()=>location.hash==='#/chars',null,{timeout:19100})
  await capture('admin-access-idle-revoked')
  assert.equal(attempts,1)
}
