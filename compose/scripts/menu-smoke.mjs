import assert from 'node:assert/strict'

// Use the loopback account only. Intercept the outgoing navigation before it can reach the old site.
export async function menuSmoke(page,url,capture,signedIn) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(600)}
  async function visit(path) {
    await page.goto(url+'#/'+path)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1900)
  }
  if (signedIn) {
    await visit('char/hero')
    await capture('inline-skills')
    await tap(328,335)
    await capture('skill-roll-menu')
    await page.keyboard.press('Escape')
    await page.waitForTimeout(500)
    await tap(360,40)
    await capture('sheet-settings-menu')
    await tap(383,780)
  }
  // The Gradle preview has no release bootstrap. Supply the split host contract
  // here. web-switch-smoke also exercises this click with the real bootstrap.
  await page.addInitScript(()=>{ window.dndLegacyPage=route=>'https://dndshare.ru'+route })
  await visit('handbook')
  await tap(32,34)
  await capture(signedIn?'menu-account':'menu-guest')
  await verifyLegacyLink(page,'https://dndshare.ru/handbook',signedIn)
}

export async function verifyLegacyLink(page,target,signedIn) {
  assert.ok(['127.0.0.1','localhost'].includes(new URL(page.url()).hostname))
  const context=page.context()
  await context.route('https://**',route=>route.fulfill({status:200,body:'legacy'}))
  const opening=context.waitForEvent('request',{predicate:r=>r.isNavigationRequest() && r.url().startsWith('https://'),timeout:5000})
  await page.mouse.click(100,signedIn?634:374)
  const request=await opening
  assert.ok(request.isNavigationRequest())
  assert.equal(request.url(),target)
  assert.equal(request.method(),'GET')
  console.log('Legacy menu link verified for',signedIn?'account':'guest')
}
