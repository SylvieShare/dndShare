export async function openResources(page,actor,uuid,shot,label){
  await page.goto('about:blank')
  const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:20000})
  await page.goto(actor.replace('/api/char/','/char/')+'?tab=abilities&session='+uuid,{waitUntil:'domcontentloaded'})
  await ready
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2100)
  await shot(page,label)
}
