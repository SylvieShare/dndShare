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
  async function open(path){
    await page.goto(url+'#/char/night'+path)
    await page.waitForSelector('canvas')
    await waitForVampireTabs(page)
  }
  if(process.argv.includes('--v20-mixed')){
    const read=async()=> (await (await page.request.get(url+'api/char/night')).json()).data.values
    const before=await read()
    await open('')
    await capture('night-imported-health',1200)
    await tap(282,499)
    assert.deepEqual(await read(),before)
    const expected=structuredClone(before)
    expected.health[1]='aggravated'
    assert.deepEqual(await save('health',282,539),expected.health)
    await open('?tab=advantages')
    await capture('night-imported-ranks',1100)
    expected.disciplines[1].value=4
    assert.deepEqual(await save('disciplines',315,259),expected.disciplines)
    await open('?tab=stats')
    await capture('night-imported-scores',950)
    await page.reload()
    await waitForVampireTabs(page)
    assert.deepEqual(await read(),expected)
    assert.equal(requests.filter(r=>r==='PATCH /char/night/data').length,2)
    return
  }
  if(process.argv.includes('--v20-rename')){
    await open('?tab=advantages')
    await capture('night-before-name',1800)
    await tap(95,218)
    await capture('night-edit-name')
    await type(125,815,'Presence')
    await capture('night-named')
    await page.setViewportSize({width:1440,height:980})
    await capture('night-name-desktop',1100)
    await page.setViewportSize({width:390,height:915})
    await capture('night-name-return',1300)
    assert.ok(!requests.some(r=>r==='PATCH /char/night/data'))
    const saved=await save('disciplines',321,881)
    assert.equal(saved[0].name,'Presence')
    assert.equal(saved[0].value,3)
    await page.reload()
    await page.waitForSelector('canvas')
    await capture('night-name-reopened',1800)
    const actual=await (await page.request.get(url+'api/char/night')).json()
    assert.deepEqual(actual.data.values.disciplines,saved)
    return
  }
  if(process.argv.includes('--v20-layout')){
    await open('?tab=advantages')
    await capture('night-ranks',1700)
    for(const [width,height,name] of [[834,1100,'tablet-ranks'],[1440,980,'desktop'],[1040,800,'narrow'],[834,1100,'tablet-return'],[390,915,'phone-return']]){
      await page.setViewportSize({width,height})
      await capture('night-'+name,1300)
      assert.ok(page.url().endsWith('?tab=advantages'))
    }
    for (const tab of ['stats','abilities']){
      await page.goto(url+'#/char/night?tab='+tab)
      await page.setViewportSize({width:834,height:1100})
      await capture('night-'+tab+'-tablet',1400)
      await page.setViewportSize({width:320,height:760})
      await capture('night-'+tab+'-small',1400)
      await capture('night-'+tab+'-settled',2100)
      assert.ok(page.url().endsWith('?tab='+tab))
    }
    assert.ok(!requests.some(r=>r==='PATCH /char/night/data'))
    // An interrupted animation used to stop between stats and abilities. A URL
    // check alone passed even while this coordinate targeted the wrong page.
    assert.equal(await save('athletics',252,219),4)
    await capture('night-resized-talent')
    const after=await (await page.request.get(url+'api/char/night')).json()
    assert.equal(after.data.values.athletics,4)
    assert.equal(after.data.values.strength,2)
    return
  }
  await open('')
  await capture('night-sheet',700)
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
  const description=await save('clan_weakness',315,418)
  assert.match(description,/<(strong|b)>искусству/)
  assert.match(description,/!/)
  await tap(88,103)
  await capture('night-attributes')
  assert.equal(await save('strength',314,222),4)
  await page.waitForTimeout(670)
  await tap(248,103)
  await capture('night-ranks')
  const records=await save('disciplines',315,221)
  assert.equal(records[0].name,'Присутствие')
  assert.equal(records[0].value,4)
  assert.equal(await save('humanity',317,731),10)
  await page.waitForTimeout(650)
  assert.equal(await save('humanity',317,731),9)
  await page.waitForTimeout(650)
  const backgrounds=await save('backgrounds',256,377)
  assert.equal(backgrounds[0].value,2)
  assert.equal(backgrounds[0].name,'')
  await capture('night-background-before-name')
  await tap(110,376)
  await type(121,815,'Allies')
  const named=await save('backgrounds',319,881)
  assert.equal(named[0].name,'Allies')
  assert.equal(named[0].value,2)
  await capture('night-background-after-name')
  await page.setViewportSize({width:834,height:1100})
  await capture('night-tablet-ranks')
  await page.setViewportSize({width:1440,height:980})
  await capture('night-desktop',1400)
  await page.setViewportSize({width:1040,height:800})
  await capture('night-narrow',1400)
  await page.setViewportSize({width:834,height:1100})
  await capture('night-tablet-return',1400)
  await page.goto(url+'#/char/night')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('night-tablet',1950)
  assert.equal((await save('health',377,542))[0],cycle[(cycle.indexOf(initial)+1)%cycle.length])
  await capture('night-wound')
  const final=(await (await page.request.get(url+'api/char/night')).json()).data.values
  assert.deepEqual(final.backgrounds,named)
  assert.equal(final.humanity,9)
  assert.deepEqual(final.disciplines,records)
  assert.equal(final.strength,4)
  assert.equal(final.clan_weakness,description)
  assert.equal(final.money.amounts['1'],272)
  assert.deepEqual(final.xp_total,experience)
  assert.equal(final.blood_pool.current,7)
}

export async function waitForVampireTabs(page,offset=0,base=false){
  // A cold sheet can still be drawing placeholders when the endpoint has already returned.
  for(let i=0;i<60;i++){
    const strip=await page.screenshot({clip:{x:12,y:82+offset,width:365,height:base?132:40}})
    const ready=await page.evaluate(async ({data,base})=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,image.width,image.height).data
      let count=0,gold=0
      for(let j=0;j<pixels.length;j+=4){
        if(j<40*image.width*4 && pixels[j+2]-pixels[j+1]>18)count++
        // Check the editable name as well as the active tab before typing.
        const x=j/4%image.width
        if(j>=85*image.width*4 && x>16 && x<110 && pixels[j]>145 &&
            pixels[j+1]>pixels[j+2]+45 && pixels[j]>pixels[j+1]+25)gold++
      }
      return count>900 && (!base || gold>18)
    },{data:strip.toString('base64'),base})
    if(ready)return
    await page.waitForTimeout(140)
  }
  throw Error('V20 tabs did not render')
}
