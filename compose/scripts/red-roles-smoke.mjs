import assert from 'node:assert/strict'
import fs from 'node:fs'

const roles=['medtech','tech','exec','nomad','solo','lawman','media','rockerboy','fixer','netrunner']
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
