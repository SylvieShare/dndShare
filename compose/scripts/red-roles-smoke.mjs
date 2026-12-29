import assert from 'node:assert/strict'
import fs from 'node:fs'

const roles=['medtech','tech','exec','nomad','solo','lawman','media','rockerboy','fixer','netrunner']
export function configureRedChecks(data){
  const values=data.runner.data.values
  values.roles=[{uid:'law',key:'lawman',rank:10},{uid:'media',key:'media',rank:10},{uid:'rock',key:'rockerboy',rank:4}]
  values.inventory.entries=[]
  values.cyberware.installations=[]
  const core=JSON.parse(fs.readFileSync(new URL('../../internal/cyberpunkred/core.json',import.meta.url)))
  data.extraRedItems=core.items.filter(row=>row.kind==='criticalInjury').map((row,i)=>({
    id:1500+i,typeId:20,name:row.name,data:{red_key:row.key,red_kind:row.kind,description:row.summary,facts:row.facts},
  }))
  data.redChecks=true
}

export async function redCheckSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const actor=url+'api/char/runner'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  const open=async(tab,height)=>{
    await page.setViewportSize({width:834,height})
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:17000})
    await page.goto(url+'#/char/runner?tab='+tab)
    await ready
    await page.waitForSelector('canvas')
    await capture('checks-'+tab,1800)
  }
  await open('roles',1870)
  for(const [role,y] of [['lawman',677],['media',997],['rockerboy',1387]]){
    await tap(110,y)
    await capture('checks-'+role)
    await page.keyboard.press('Escape')
    await page.waitForTimeout(500)
  }
  assert.equal(requests.filter(r=>r.endsWith('runner/red-roll')).length,0)
  await tap(110,1387)
  await tap(216,982)
  await page.keyboard.type('12')
  await tap(631,1055)
  await capture('checks-critical')
  await tap(698,1810)
  await capture('checks-critical-detail')
  assert.equal(requests.filter(r=>r.endsWith('runner/red-roll')).length,1)
  await open('combat',1350)
  await tap(90,1150)
  await capture('checks-injury-prompt')
  await tap(631,727)
  await capture('checks-injury-result')
  const values=(await (await page.request.get(actor)).json()).data.values
  assert.equal(values.health.injuries[0].key,'criticalinjury-foreign-object')
  assert.equal(values.health.current,40)
  assert.equal(values.luck.current,6)
  assert.equal(requests.filter(r=>r.endsWith('runner/red-roll')).length,2)
  await open('combat',1350)
  assert.equal(requests.filter(r=>r.endsWith('runner/red-roll')).length,2)
}

export function configureRedRoles(data){
  const core=JSON.parse(fs.readFileSync(new URL('../../internal/cyberpunkred/core.json',import.meta.url)))
  data.extraRedItems=core.items.filter(i=>['vehicle','pharmaceutical'].includes(i.kind)).map((row,i)=>({
    id:1300+i,typeId:20,name:row.name,data:{red_key:row.key,red_kind:row.kind,facts:row.facts},
  }))
  for (const [i,key] of roles.entries()){
    const character=structuredClone(data.runner)
    character.id=910+i
    character.uuid='role-'+key
    const choices=key==='medtech'?{pharmaceuticals:1,cryosystem:2,surgery:1,knownRecipes:['pharma-antibiotic']}:{}
    character.data.values.roles=[{key,uid:'specialist',rank:4,choices}]
    data.heroes.set(character.uuid,character)
  }
}

export async function redRoleSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  const open=async key=>{
    await page.goto('about:blank')
    const actor=url+'api/char/role-'+key
    const ready=page.waitForResponse(r=>r.url()===actor&&r.ok(),{timeout:17000})
    await page.goto(url+'#/char/role-'+key+'?tab=roles')
    await ready
    await page.waitForSelector('canvas')
    await capture('role-'+key,1700)
    assert.ok(page.url().endsWith('?tab=roles'))
  }
  await page.setViewportSize({width:834,height:1350})
  await open('medtech')
  const actor=url+'api/char/role-medtech'
  const read=async()=> (await (await page.request.get(actor)).json()).data.values.roles[0].choices
  await tap(705,756)
  assert.deepEqual((await read()).knownRecipes,['pharma-antibiotic'])
  assert.equal(requests.filter(r=>r.startsWith('PATCH ')).length,0)
  await tap(140,941)
  await capture('role-surgery')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(107,1173)
  await capture('role-manufacture')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(727,1114)
  await capture('role-forgot')
  assert.deepEqual((await read()).knownRecipes,[])
  await tap(705,756)
  await capture('role-decreased')
  assert.equal((await read()).pharmaceuticals,0)
  assert.equal(requests.filter(r=>r==='PATCH /char/role-medtech/data').length,2)
  for(const key of roles.slice(1))await open(key)
}
