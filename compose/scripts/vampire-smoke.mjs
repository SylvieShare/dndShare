import assert from 'node:assert/strict'

export async function vampireSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const route=url+'api/char/night/data'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:65});await page.waitForTimeout(500)}
  const type=async(x,y,value)=>{
    await tap(x,y)
    await page.keyboard.press('Control+a')
    await page.keyboard.type(value,{delay:55})
    await page.waitForTimeout(300)
  }
  async function save(path,x,y) {
    const change=page.waitForResponse(r=>r.request().method()==='PATCH' && r.url()===route,{timeout:7800})
    await tap(x,y)
    const result=await change
    assert.equal(result.status(),200)
    return result.request().postDataJSON().patches.find(p=>p.path.join('.')==='values.'+path).value
  }
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/char/night')
  await capture('night-sheet',1550)
  const initial=(await (await page.request.get(url+'api/char/night')).json()).data.values.health?.[0] ?? ''
  const cycle=['','bashing','lethal','aggravated']
  assert.ok(cycle.includes(initial))
  for (let step=1;step<=cycle.length;step++) {
    const mark=cycle[(cycle.indexOf(initial)+step)%cycle.length]
    assert.equal((await save('health',282,499))[0],mark)
    await page.waitForTimeout(460)
  }
  await page.mouse.move(160,750)
  await page.mouse.wheel(0,1640)
  await capture('night-xp',920)
  assert.deepEqual(await save('blood_pool',248,502),{current:7,max:20})
  await page.waitForTimeout(710)
  await page.mouse.move(160,750)
  await page.mouse.wheel(0,1040)
  await page.waitForTimeout(560)
  await tap(237,700)
  await capture('night-earn')
  await type(170,673,'128')
  await tap(317,731)
  await capture('night-extra')
  await type(135,803,'Boon')
  await type(291,803,'3')
  await tap(244,802)
  await capture('night-calculated')
  const experience=await save('xp_total',320,878)
  assert.equal(experience.base,128)
  assert.deepEqual(experience.bonuses,[
    {value:4,name:'Сцена',readonly:true,source_label:'Пролог'},
    {value:-3,name:'Boon'}
  ])
  await page.waitForTimeout(730)
  await page.mouse.move(160,750)
  await page.mouse.wheel(0,1040)
  await page.waitForTimeout(600)
  await tap(203,860)
  await capture('night-wallet')
  await type(148,533,'7*8')
  await capture('night-calculator')
  assert.equal(await save('money.amounts.1',310,811),272)
  await capture('night-paid')
  await tap(356,397)
  await tap(279,105)
  await capture('night-weakness')
  await tap(139,214)
  await capture('night-rich')
  await page.mouse.click(180,369)
  await page.keyboard.press('End')
  await page.keyboard.type('!',{delay:85})
  await capture('night-rich-new')
  const description=await save('clan_weakness',268,704)
  assert.match(description,/<(strong|b)>искусству/)
  assert.match(description,/!/)
  await tap(88,103)
  await capture('night-attributes')
  assert.equal(await save('strength',314,222),4)
  await page.waitForTimeout(670)
  await tap(239,103)
  await capture('night-ranks')
  const records=await save('disciplines',315,221)
  assert.equal(records[0].name,'Присутствие')
  assert.equal(records[0].value,4)
  await page.setViewportSize({width:834,height:1100})
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('night-tablet',1950)
  assert.equal((await save('health',377,542))[0],cycle[(cycle.indexOf(initial)+1)%cycle.length])
  await capture('night-wound')
}
