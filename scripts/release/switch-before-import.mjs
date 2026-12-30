import assert from 'node:assert/strict'
import path from 'node:path'
import {recoverySmoke} from '../../compose/scripts/recovery-smoke.mjs'
import {readVueQueue} from './switch-prior.mjs'
import {wizardButton} from './switch-wizards.mjs'
import {waitForShell} from './switch-engines.mjs'
import {waitForCanvasLabel} from '../../compose/scripts/canvas-actions.mjs'

const draft='dnd-create-wizard-v2'
const get=(page,name,key)=>page.evaluate(([name,key])=>new Promise((resolve,reject)=>{
  const request=indexedDB.open(name,1)
  request.onerror=()=>reject(request.error)
  request.onsuccess=()=>{
    const db=request.result
    const row=db.transaction('records').objectStore('records').get(key)
    row.onsuccess=()=>{db.close();resolve(row.result??null)}
    row.onerror=()=>reject(row.error)
  }
}),[name,key])
const saved=(page,key)=>get(page,'dndshare-compose',key)
const prior=(page,key)=>get(page,'dndshare-local',key)
async function until(page,check){
  const limit=Date.now()+14000
  do{
    if(await check())return
    await page.waitForTimeout(140)
  }while(Date.now()<limit)
  assert.fail('Timed out waiting for '+check.toString())
}

// A real old Vue client clears both storage locations when another account returns.
// Move between actual pages on the same origin; never seed an archive or a receipt.
export function beforeVueImport(origin,output,identity,requests,select){
  const wizard=origin+'/#/chars/new?system=dnd5e'
  const claim=page=>waitForCanvasLabel(page,{x:125,y:232,width:140,height:22})
  const snapshot='sealed-vue:v1:7'
  const count=()=>requests.filter(r=>r.startsWith('PATCH /char/hero/data')).length
  let initial
  return {
    async create(page){
      await page.goto(origin+'/chars/new?system=dnd5e')
      for(const label of ['Далее','Полуэльф'])await page.getByText(label,{exact:true}).last().click({timeout:12000})
      await page.waitForFunction(k=>JSON.parse(localStorage.getItem(k))?.race?.id===50,draft,{timeout:10000})
    },
    async expire(page){
      await page.evaluate(()=>new Promise((resolve,reject)=>{
        const request=indexedDB.open('dndshare-local',1)
        request.onerror=()=>reject(request.error)
        request.onsuccess=()=>{
          const db=request.result,tx=db.transaction('records','readwrite')
          const store=tx.objectStore('records'),row=store.get('identity')
          row.onsuccess=()=>store.put({...row.result,expiresAt:Date.now()-60000},'identity')
          tx.oncomplete=()=>{db.close();resolve()}
          tx.onabort=()=>reject(tx.error)
        }
      }))
    },
    async rollback(page,entry){
      initial=count()
      await until(page,async()=>!!await saved(page,snapshot))
      const sealed=await saved(page,snapshot)
      assert.ok(sealed.length>100 && !sealed.includes('note from Vue') && !sealed.includes('Полуэльф'))
      assert.ok((await prior(page,'identity')).expiresAt<Date.now())
      await page.setViewportSize({width:390,height:915})
      await page.goto(wizard)
      await claim(page)
      await page.screenshot({path:path.join(output,'expired-owner.png')})
      assert.equal(await saved(page,'account:7:wizard:1'),null)
      identity.id=9
      await page.reload()
      await until(page,async()=>JSON.parse(await saved(page,'profile'))?.user.id===9)
      await page.waitForSelector('canvas')
      await page.waitForTimeout(1100)
      await page.mouse.click(190,244)
      await page.waitForTimeout(500)
      await page.mouse.click(180,172)
      await page.waitForTimeout(500)
      await page.mouse.click(280,555)
      await page.waitForTimeout(650)
      assert.notEqual(JSON.parse(await saved(page,'account:9:wizard:1'))?.selected?.race,50)
      assert.equal(await saved(page,'sealed-vue:v1:9'),null)
      assert.equal(await saved(page,snapshot),sealed)
      await page.screenshot({path:path.join(output,'different-owner.png')})
      select('split')
      if(!process.argv.includes('--dev')){
        await page.evaluate(async()=>{await (await navigator.serviceWorker.ready).update()})
        await waitForShell(page,'retired')
      }
      await page.goto(origin+'/handbook')
      await page.locator('.hb-landing').waitFor({timeout:15000})
      await until(page,async()=> (await prior(page,'identity'))?.payload.user.id===9)
      assert.equal(await prior(page,entry.key),null)
      assert.equal(await page.evaluate(k=>localStorage.getItem(k),draft),null)
      assert.equal(await saved(page,snapshot),sealed)
      assert.equal(count(),initial)
      identity.id=7
      select('standalone')
      await page.goto(origin+'/#/account')
      await until(page,async()=>JSON.parse(await saved(page,'profile'))?.user.id===7)
    },
    async verify(page,entry,lostReply){
      await page.goto(wizard)
      await claim(page)
      await page.screenshot({path:path.join(output,'unclaimed.png')})
      await page.mouse.click(190,244,{delay:70})
      await wizardButton(page,output)
      await page.mouse.click(180,172,{delay:70})
      await page.waitForTimeout(500)
      await page.mouse.click(280,await wizardButton(page,output,true),{delay:60})
      await until(page,async()=>JSON.parse(await saved(page,'account:7:wizard:1'))?.selected?.race===50)
      assert.equal(await prior(page,entry.key),null)
      assert.equal(count(),initial+Number(!lostReply))
      await page.waitForTimeout(500)
      await page.screenshot({path:path.join(output,'restored-owner.png')})
      await page.reload()
      await page.waitForSelector('canvas')
      await until(page,async()=>await saved(page,snapshot)===null)
      assert.equal(JSON.parse(await saved(page,'account:7:wizard:1')).selected.race,50)
      assert.equal(count(),initial+Number(!lostReply))
      console.log('Expired wizard and Vue journal survived account switch and rollback', {lostReply, confirmedOnce:true})
    },
  }
}

// Edit through the previous map editor. No writes to IndexedDB or localStorage from the harness.
export async function recoverPriorMap(browser,origin,output,identity,requests,select,lostReply){
  assert.ok(['localhost','127.0.0.1'].includes(new URL(origin).hostname))
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:1360,height:940}})
  await context.route(/^https:/,route=>route.abort())
  const url=origin+'/#/account'
  const endpoint=origin+'/api/maps/library'
  const count=()=>requests.filter(r=>r==='PATCH /maps/library').length
  const name='Башня из старого редактора'
  const snapshot='sealed-vue:v1:7'
  try {
    identity.id=7
    select('split')
    const vue=await context.newPage()
    const {revision}=await (await context.request.get(endpoint)).json()
    const blocked=[]
    const initial=count()
    await vue.route(endpoint,async route=>{
      if(route.request().method()!=='PATCH')return route.continue()
      blocked.push(route.request().postDataJSON())
      if(lostReply && blocked.length===1)assert.ok((await route.fetch()).ok())
      await route.abort('failed')
    })
    await vue.goto(origin+'/maps/editor?id=library')
    await vue.getByText('Настройки',{exact:true}).last().click({timeout:15000})
    const input=vue.getByLabel('Название карты',{exact:true})
    await input.fill(name,{timeout:6000})
    await input.blur()
    await until(vue,()=>blocked.length>0)
    await vue.waitForTimeout(900)
    await vue.screenshot({path:path.join(output,'vue-pending-map.png')})
    await vue.close()
    for(const packet of blocked)assert.deepEqual(packet,blocked[0])
    assert.equal(count(),initial+Number(lostReply))
    select('standalone')
    const page=await context.newPage()
    await page.setViewportSize({width:390,height:915})
    await page.goto(url)
    await page.waitForSelector('canvas')
    const entry=await readVueQueue(page,'journal:dndshare.document-pending.v1.7:map:library')
    assert.deepEqual(JSON.parse(entry.record).flight.packet,blocked[0])
    await until(page,async()=>!!await saved(page,snapshot))
    const sealed=await saved(page,snapshot)
    assert.ok(!sealed.includes(name))
    identity.id=9
    await page.reload()
    await until(page,async()=>JSON.parse(await saved(page,'profile'))?.user.id===9)
    assert.equal(await saved(page,'sealed-vue:v1:9'),null)
    assert.equal(await saved(page,snapshot),sealed)
    select('split')
    if(!process.argv.includes('--dev')){
      await page.evaluate(async()=>{await (await navigator.serviceWorker.ready).update()})
      await waitForShell(page,'retired')
    }
    await page.goto(origin+'/handbook')
    await page.locator('.hb-landing').waitFor({timeout:15000})
    await until(page,async()=> (await prior(page,'identity'))?.payload.user.id===9)
    assert.equal(await prior(page,entry.key),null)
    identity.id=7
    select('standalone')
    await page.goto(url)
    await until(page,async()=>JSON.parse(await saved(page,'profile'))?.user.id===7)
    assert.equal(count(),initial+Number(lostReply))
    await recoverySmoke(page,origin+'/',async(label,delay=600)=>{
      await page.waitForTimeout(delay)
      await page.screenshot({path:path.join(output,'map-'+label+'.png')})
    },requests,{onAccount:true,...entry,map:true,archived:true,lostReply})
    const after=await (await context.request.get(endpoint)).json()
    assert.equal(after.name,name)
    assert.equal(after.revision,revision+1)
    assert.equal(count(),initial+1)
    await until(page,async()=>await saved(page,snapshot)===null)
    console.log('Personal map recovered once',{lostReply})
  } finally {await context.close()}
}
