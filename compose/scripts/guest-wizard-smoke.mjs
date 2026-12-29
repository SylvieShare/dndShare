import {createsCharacter,creationResponse} from './wizard-requests.mjs'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

function redDraft() {
  const {required,skills,profile}=JSON.parse(readFileSync(new URL('../shared/build/generated/playerRules/red.json',import.meta.url),'utf8'))
  const ranks=Object.fromEntries(required.map(key=>[key,2]))
  const cost=s=>s.costMultiplier||1
  let remaining=profile.skillBudget-skills.reduce((sum,s)=>sum+(ranks[s.key]||0)*cost(s),0)
  for(const s of skills.slice().sort((a,b)=>cost(a)-cost(b))) {
    const n=ranks[s.key]||0
    const add=Math.min(profile.skillMax-n,Math.floor(remaining/cost(s)))
    if(add>0)ranks[s.key]=n+add
    remaining-=add*cost(s)
  }
  assert.equal(remaining,0)
  return {role:'tech',method:'complete',step:6,name:'Тала',skills:ranks,
    specializations:Object.fromEntries(skills.map(s=>[s.key,'Пример'])),roleLife:{home:'Мастерская'}}
}

// The server and credentials are synthetic. Never open a remote account.
export async function guestWizardSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const red=process.argv.includes('--guest-red')
  const key=red?'red-wizard:4':'wizard:1'
  const fresh=process.argv.includes('--no-conflict')
  const keep=process.argv.includes('--keep-account')
  assert(!(fresh && keep))
  // The account uses a different game system from the active guest draft.
  await page.route(url+'api/user/auth',async route=>{
    const response=await route.fetch()
    const reply=await response.json()
    if(reply.user&&!red)reply.user.gameContext={sourceId:3,sourceName:'Cyberpunk',version:'RED',sourceVersionId:4}
    await route.fulfill({response,json:reply})
  })
  await page.goto(url+'#/handbook')
  await page.waitForTimeout(1700)
  async function record(key,value) {
    return page.evaluate(({key,value})=>new Promise((resolve,reject)=>{
      const db=indexedDB.open('dndshare-compose',1)
      db.onerror=()=>reject(db.error)
      db.onsuccess=()=>{
        const tx=db.result.transaction('records',value?'readwrite':'readonly')
        const store=tx.objectStore('records')
        const op=value?store.put(JSON.stringify(value),key):store.get(key)
        tx.oncomplete=()=>{db.result.close();resolve(value||JSON.parse(op.result||'null'))}
        tx.onerror=()=>reject(tx.error)
      }
    }),{key,value})
  }
  if(red)await record('guest:edition',{sourceId:3,sourceName:'Cyberpunk',version:'RED',sourceVersionId:4})
  const guest=red?redDraft():{version:'2014',editionId:1,step:5,name:'Тала',selected:{race:50,charClass:51,background:52},
    assignments:{STR:0,DEX:1,CON:2,INT:3,WIS:4,CHA:5},buyEquipment:true,
    wealth:{classKey:'bard',gold:125,rolls:[],multiplier:10},persona:{traits:'<p>Гостевой выбор</p>'}}
  await record('guest:'+key,guest)
  if (!fresh) await record('account:7:'+key,{...guest,name:'Ранее сохранённый'})
  await record('account:9:'+key,{...guest,name:'Другой игрок'})
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1800)
  await page.goto(url+'#/chars/new')
  await page.waitForURL(url+'#/chars/new')
  await page.waitForTimeout(2600)
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(600)}
  await capture((red?'guest-red-':'guest-')+'first')
  if (process.argv.includes('--quick-exit')) {
    await tap(125,red?248:212)
    await page.keyboard.press('Control+a')
    await page.keyboard.insertText('Last edit')
    await page.mouse.click(32,35)
    await page.waitForFunction(()=>!location.hash.includes('chars/new'),null,{timeout:5000})
    await page.waitForTimeout(500)
    const saved=await record('guest:'+key)
    assert.equal(saved.name,'Last edit')
    assert.equal(saved.step,guest.step)
    assert.equal((await record('account:9:'+key)).name,'Другой игрок')
    await page.goto(url+'#/chars/new')
    await page.reload()
    await page.waitForSelector('canvas')
    await capture(red?'quick-red':'quick-dnd',2400)
    assert.equal((await record('guest:'+key)).name,'Last edit')
    assert(!requests.some(createsCharacter))
    return
  }
  await tap(332,880)
  await capture((red?'guest-red-':'guest-')+'login')
  await tap(252,881)
  assert.equal((await record('guest:'+key)).name,guest.name)
  await tap(332,880)
  await tap(72,677)
  await page.keyboard.type('demo',{delay:100})
  await page.waitForTimeout(380)
  await tap(78,747)
  await page.keyboard.type('demo',{delay:100})
  await page.waitForTimeout(400)
  const login=page.waitForResponse(r=>r.url()===url+'api/user/auth',{timeout:8000})
  await tap(333,884)
  assert.equal((await (await login).json()).auth,true)
  await page.waitForTimeout(3000)
  await capture((red?'guest-red-':'guest-')+'after-login')
  assert.equal((await record('account:9:'+key)).name,'Другой игрок')
  if (!fresh) {
    assert.equal((await record('account:7:'+key)).name,'Ранее сохранённый')
    assert.equal((await record('guest:'+key)).name,guest.name)
    assert.ok(!requests.some(createsCharacter))
    await tap(237,keep?582:530)
    await page.waitForTimeout(2100)
  }
  await capture((red?'guest-red-':'guest-')+'resumed')
  const imported=await record('account:7:'+key)
  const expected=keep?'Ранее сохранённый':guest.name
  assert.equal(imported.name,expected)
  if(red) {
    assert.deepEqual(imported.skills,guest.skills)
    assert.equal(imported.role,guest.role)
  } else {
    assert.deepEqual(imported.persona,guest.persona)
    assert.deepEqual(imported.selected,guest.selected)
  }
  assert.equal((await record('guest:'+key))?.name,keep?guest.name:undefined)
  assert.equal((await record('account:9:'+key)).name,'Другой игрок')
  assert.ok(!requests.some(createsCharacter))
  const saved=page.waitForResponse(creationResponse,{timeout:8000})
  await tap(330,883)
  const response=await saved
  assert.ok(response.ok())
  const body=response.request().postDataJSON()
  assert.equal(body.sourceVersionId,red?4:1)
  if(red){
    assert.equal(body.data.values.identity.handle,expected)
    assert.equal(body.data.values.roles[0].key,guest.role)
    assert.deepEqual(body.data.values.lifepath.roleSpecific,guest.roleLife)
  }else{
    assert.equal(body.data.values.person_traits,guest.persona.traits)
    assert.equal(body.data.values.name,expected)
  }
  assert.equal(requests.filter(createsCharacter).length,1)
  await page.waitForURL(/#\/char\/test-/, {timeout:8000})
  assert.equal(await record('account:7:'+key),null)
  assert.equal((await record('account:9:'+key)).name,'Другой игрок')
  console.log('Guest wizard passed',fresh?'fresh':keep?'keep':'replace')
}
