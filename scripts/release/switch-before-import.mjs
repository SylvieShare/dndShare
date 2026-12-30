import assert from 'node:assert/strict'
import path from 'node:path'
import {createHash} from 'node:crypto'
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
      const confirmY=await wizardButton(page,output,true)
      await page.screenshot({path:path.join(output,'archived-wizard-confirm.png')})
      await page.mouse.click(280,confirmY,{delay:60})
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

export function configurePriorDocument(data,kind){
  if(kind==='world')data.worlds.push({id:'atlas1',revision:1,name:'Архипелаг',imageId:1,
    imageUrl:'/api/storage/images/1',current:true,routes:[]})
  if(kind==='command'){
    Object.assign(data.party.participants[0],{templateId:1,templateName:'DND5',version:data.hero.version,hpMaximum:29})
    Object.assign(data.hero,{userId:8,publicVisible:true})
  }
}

const documents={
  command:{resource:'/char/hero/data',key:'character-command:7:hero',editor:'/sessions/table?view=story'},
  map:{resource:'/maps/library',key:'7:map:library',editor:'/maps/editor?id=library'},
  battle:{resource:'/sessions/table/encounter',key:'encounter:7:table',editor:'/sessions/table'},
  table:{resource:'/sessions/table/maps/copy',key:'7:session-map:table:copy',editor:'/sessions/table?view=maps',id:'copy'},
  world:{resource:'/sessions/table/global-maps/atlas1',key:'7:global-map:table:atlas1',editor:'/sessions/table?view=globalMaps',id:'atlas1'},
}

async function renameMap(vue,kind,name){
  if(kind==='map'){
    await vue.getByText('Настройки',{exact:true}).last().click({timeout:15000})
    const input=vue.getByLabel('Название карты',{exact:true})
    await input.fill(name,{timeout:6000})
    await input.blur()
  }else if(kind==='world'){
    await vue.getByText('Карты мира',{exact:true}).last().click({timeout:12000})
    await vue.getByLabel('Переименовать карту Архипелаг',{exact:true}).click({timeout:6000})
    await vue.getByLabel('Название карты Архипелаг',{exact:true}).fill(name)
    await vue.getByLabel('Сохранить название',{exact:true}).click()
  }else{
    await vue.getByText('Карты',{exact:true}).last().click({timeout:12000})
    await vue.getByLabel('Переименовать карту «Затопленный зал»',{exact:true}).click({timeout:6000})
    await vue.getByLabel('Название карты сессии',{exact:true}).fill(name)
    await vue.getByLabel('Название карты сессии',{exact:true}).press('Enter')
  }
}

// Journals are created by the previous client. No harness writes to browser storage.
export async function recoverPriorDocument(browser,origin,output,identity,requests,select,lostReply,kind,revoke){
  assert.ok(['localhost','127.0.0.1'].includes(new URL(origin).hostname))
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:1360,height:940}})
  await context.route(/^https:/,route=>route.abort())
  const url=origin+'/#/account'
  const {resource,key,editor,id}=documents[kind]
  const battle=kind==='battle',command=kind==='command'
  const endpoint=origin+'/api'+resource
  const count=()=>requests.filter(r=>r==='PATCH '+resource).length
  const readPath=id||command?resource.slice(0,resource.lastIndexOf('/')):resource
  const read=async()=>{
    const result=await (await context.request.get(origin+'/api'+readPath)).json()
    return id?result.maps.find(m=>m.id===id):result
  }
  const name='Башня из старого редактора'
  const snapshot='sealed-vue:v1:7'
  try {
    identity.id=7
    select('split')
    const vue=await context.newPage()
    const before=await read()
    const blocked=[]
    const initial=count()
    await vue.route(endpoint,async route=>{
      if(route.request().method()!=='PATCH')return route.continue()
      blocked.push(route.request().postDataJSON())
      if(lostReply && blocked.length===1)assert.ok((await route.fetch()).ok())
      await route.abort('failed')
    })
    // Vue inserts the party member missing from the fixture's encounter reserve.
    await vue.goto(origin+editor)
    if(command){
      await vue.getByLabel(/Здоровье: 21 из/).first().click({timeout:15000})
      for(const name of ['4','Лечение'])await vue.getByRole('button',{name,exact:true}).last().click({timeout:6000})
    }else if(!battle)await renameMap(vue,kind,name)
    await until(vue,()=>blocked.length>0)
    await vue.waitForTimeout(900)
    await vue.screenshot({path:path.join(output,'vue-pending-'+kind+'.png')})
    // The encounter editor has a final keepalive flush during pagehide.
    // Navigate away while the interceptor is still alive to catch that request.
    await vue.goto('about:blank')
    await vue.waitForTimeout(300)
    await vue.close()
    for(const packet of blocked)assert.deepEqual(packet,blocked[0])
    assert.equal(count(),initial+Number(lostReply))
    select('standalone')
    const page=await context.newPage()
    await page.setViewportSize({width:390,height:915})
    await page.goto(url)
    await page.waitForSelector('canvas')
    const entry=await readVueQueue(page,'journal:dndshare.document-pending.v1.'+key)
    assert.deepEqual(JSON.parse(entry.record).flight.packet,blocked[0])
    await until(page,async()=>!!await saved(page,snapshot))
    const sealed=await saved(page,snapshot)
    assert.ok(!sealed.includes(name) && !sealed.includes(blocked[0].mutationId))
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
    if(kind!=='map'){
      const scope={path:command?'/api/char/hero/history?before=1':'/api/sessions/table',command,checks:0}
      revoke(scope)
      const reads=requests.filter(r=>r==='GET '+readPath).length
      await page.waitForSelector('canvas')
      await page.waitForTimeout(1400)
      await page.mouse.click(350,112)
      await page.waitForTimeout(850)
      await page.mouse.click(260,215)
      await until(page,()=>scope.checks>0)
      await page.waitForTimeout(850)
      await page.screenshot({path:path.join(output,'denied-'+kind+'.png')})
      assert.equal(requests.filter(r=>r==='GET '+readPath).length,reads)
      assert.equal(count(),initial+Number(lostReply))
      assert.equal(await saved(page,snapshot),sealed)
      revoke(null)
      await page.reload()
    }
    const receipt='sha256:'+createHash('sha256').update(entry.record).digest('hex')
    await recoverySmoke(page,origin+'/',async(label,delay=600)=>{
      // A lost response can require a second history read. Never reload while
      // the confirmation and its encrypted checkpoint are still being committed.
      if(label==='recovery-saved'){
        await until(page,async()=>await saved(page,'account:7:recovery:completed:'+entry.key)===receipt)
        assert.equal(await saved(page,'account:7:recovery:attempt:'+entry.key),null)
      }
      await page.waitForTimeout(delay)
      await page.screenshot({path:path.join(output,kind+'-'+label+'.png')})
    },requests,{onAccount:true,...entry,resource,archived:true,lostReply})
    const after=await read()
    if(command){
      assert.equal(after.data.values.hp.current,25)
      assert.equal(after.version,before.version+1)
    }else if(battle){
      assert.equal(after.data.combatants.filter(c=>c.uid==='p-27').length,1)
      assert.equal(after.version,before.version+1)
    }else{
      assert.equal(after.name,name)
      assert.equal(after.revision,before.revision+1)
    }
    assert.equal(count(),initial+1)
    await until(page,async()=>await saved(page,snapshot)===null)
    console.log('Recovered once',{kind,lostReply})
  } catch(error) {
    for(const tab of context.pages()){
      if(!tab.isClosed())await tab.screenshot({path:path.join(output,kind+'-failure.png'),timeout:4500}).catch(()=>{})
    }
    throw error
  } finally {await context.close()}
}
