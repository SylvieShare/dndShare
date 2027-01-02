import assert from 'node:assert/strict'

// Use the loopback account only. Intercept the outgoing navigation before it can reach the old site.
export async function menuSmoke(page,url,capture,signedIn) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(600)}
  async function visit(path) {
    if(page.url()!==url+'#/'+path)await page.goto(url+'#/'+path)
    if(!process.argv.includes('--drawer-check'))await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1900)
  }
  if(process.argv.includes('--drawer-check')){
    const engine=page.context().browser().browserType().name()
    const shot=(name,ms)=>capture(engine+'-'+(signedIn?'owner-':'guest-')+name,ms)
    await visit('handbook')
    const {panel,closed,opened}=await verifyDrawerKeyboard(page,shot)
    const client=engine==='chromium'?await page.context().newCDPSession(page):null
    async function drag(from,to,dy=0){
      const touch=(type,x,y)=>client.send('Input.dispatchTouchEvent',{type,touchPoints:type==='touchEnd'?[]:[{x,y}]})
      await touch('touchStart',from,435)
      for(let step=1;step<=8;step++){
        await touch('touchMove',from+(to-from)*step/8,435+dy*step/8)
        await page.waitForTimeout(24)
      }
      await touch('touchEnd')
      await page.waitForTimeout(730)
    }
    if(client){
      await drag(28,253)
      await shot('workspace-content-drag')
      assert.ok((await panel()).equals(closed),'a drag inside content must not open the drawer')
      await drag(5,38)
      await shot('workspace-short-drag')
      assert.ok((await panel()).equals(closed),'a short edge drag must not open the drawer')
      await drag(6,270)
      await shot('workspace-edge')
      assert.ok((await panel()).equals(opened),'a committed edge gesture must open the drawer')
    }else await tap(32,34)
    await tap(364,387)
    assert.ok((await panel()).equals(closed),'outside click did not dismiss the drawer')
    await tap(32,34)
    for(const width of [834,1200,1199,390]){
      await page.setViewportSize({width,height:915})
      await shot('workspace-resize-'+width,790)
    }
    assert.ok((await panel()).equals(closed),'resized drawer covers the page')
    await tap(32,34)
    assert.ok((await panel()).equals(opened),'first tap after resize must work')
    await tap(252,29)
    assert.ok((await panel()).equals(closed))
    await tap(32,34)
    await tap(98,94)
    await page.keyboard.type('archer',{delay:60})
    await shot('workspace-search',450)
    await page.keyboard.press('Enter')
    await page.waitForURL(u=>u.hash.includes('archer'),{timeout:5500})
    await shot('workspace-search-result',1100)
    if(client&&signedIn){
      await visit('char/hero')
      const strip=()=>page.screenshot({clip:{x:4,y:154,width:172,height:40}})
      const first=await strip()
      await drag(348,48)
      const second=await strip()
      assert.ok(!second.equals(first))
      await drag(7,270)
      await shot('workspace-sheet')
      assert.ok((await panel()).equals(opened))
      await tap(364,387)
      assert.ok((await strip()).equals(second),'edge gesture switched the sheet tab')
      await drag(42,330)
      assert.ok((await strip()).equals(first),'sheet swipe stopped working after the drawer closed')
    }
    await client?.detach()
    return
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

// The caller opens the guest handbook in a fresh 390 × 915 page.
export async function verifyAboutLegacyLink(page,target) {
  assert.ok(['127.0.0.1','localhost'].includes(new URL(page.url()).hostname))
  await page.bringToFront()
  await page.waitForTimeout(600)
  await page.mouse.click(32,34)
  await page.waitForTimeout(600)
  await page.mouse.click(100,795)
  const close=page.getByRole('button',{name:'Закрыть',exact:true})
  const link=page.getByRole('button',{name:'Открыть прежнюю версию',exact:true})
  await close.waitFor()
  if(target){
    const context=page.context()
    await context.route('https://**',route=>route.fulfill({status:200,body:'legacy'}))
    await link.waitFor()
    const [request]=await Promise.all([
      context.waitForEvent('request',{predicate:r=>r.isNavigationRequest()&&r.url().startsWith('https://'),timeout:5000}),
      page.mouse.click(147,468),
    ])
    assert.equal(request.url(),target)
  }else assert.equal(await link.count(),0)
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

// Compare the stable panel region outside the focus ring and check the route independently.
export async function verifyDrawerKeyboard(page,shot){
  const panel=()=>page.screenshot({clip:{x:10,y:74,width:216,height:76}})
  const closed=await panel()
  const initialUrl=page.url()
  await page.mouse.click(32,34)
  await page.waitForTimeout(600)
  await shot('workspace-open')
  const opened=await panel()
  assert.ok(!opened.equals(closed))
  await page.keyboard.press('Escape')
  await shot('workspace-escape',800)
  assert.ok((await panel()).equals(closed),'Escape must close the application drawer')
  await page.keyboard.press('Enter')
  await shot('workspace-return',850)
  assert.ok((await panel()).equals(opened),'Enter must reopen the drawer from the restored trigger')
  assert.ok(page.url()===initialUrl,'hidden logo intercepted the keyboard')
  await page.keyboard.press('Enter')
  await shot('workspace-keyboard-dismiss',700)
  assert.ok((await panel()).equals(closed),'the close button should receive focus')
  assert.ok(page.url()===initialUrl)
  return {panel,closed,opened}
}
