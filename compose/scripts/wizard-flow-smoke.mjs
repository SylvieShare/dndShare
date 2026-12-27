import assert from 'node:assert/strict'
import fs from 'node:fs'

export function wizardFixture(data){
  if(process.argv.includes('--edition-2024')){
    for(const item of data.items)item.compatibility=[{sourceVersionId:2,status:'native'}]
    data.items.find(i=>i.id===52).data.origin_feat_id=55
    data.items.find(i=>i.id===55).data.category='origin'
  }
  if(!data.types.some(t=>t.id===1))data.types.push({id:1,name:'Оружие',countItems:1})
  data.items.push({...data.items[0],id:9805,name:'Учебный клинок',nameEn:'Practice blade',typeId:1,
    data:{available_in_starting_shop:true,cost:{value:2,suggest_id:3},weight:1}})
}

export async function wizardFlow(page,url,capture,requests,review=null) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const red=review?.red??process.argv.includes('--red-flow')
  const revised=process.argv.includes('--edition-2024')
  assert(!(red&&revised))
  const screen=async(w,h)=>{await page.setViewportSize({width:w,height:h});await page.waitForTimeout(500)}
  await screen(390,915)
  if(red){
    const snapshot=JSON.parse(fs.readFileSync(new URL('../build/creation-parity/snapshot.json',import.meta.url)))
    const items=snapshot.red.map(i=>({...i,iconImageUrl:null,coverImageUrl:null}))
    await page.route(url+'api/cyberpunk-red/catalogue',route=>route.fulfill({json:{items}}))
  }
  await page.goto(url+'#/chars/new'+(red?'?system=cyberpunk-red':''))
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2100)
  async function tap(x,y){await page.mouse.click(x,y,{delay:35});await page.waitForTimeout(540)}
  const next=()=>tap(331,880)
  const back=()=>tap(68,880)
  const prefix=red?'flow-red-':revised?'flow-2024-':'flow-dnd-'
  const shot=async label=>capture(prefix+label,400)
  const stage=async label=>{
    await shot(label)
    if(review||process.argv.includes('--wizard-layout')){
      for(const [w,h] of [[834,1100],[1440,980]]){
        await screen(w,h)
        await shot(label+'-'+w)
      }
      await screen(390,915)
    }
  }
  const created=()=>requests.filter(r=>r==='POST /chars').length
  assert.equal(created(),0)
  if(revised){await tap(142,366);await page.waitForTimeout(1350)}
  await stage('start')
  if(red){
    await tap(135,340)
    await shot('confirm-role')
    await tap(285,519)
    await shot('selected')
    await next()
    await stage('life')
    await next()
    await stage('method')
    await tap(115,288)
    await shot('confirm-method')
    await tap(285,519)
    await next()
    await stage('stats')
    await tap(105,296)
    await stage('rolled')
    await next()
    await stage('skills')
    await back()
    await shot('return-stats')
    await next()
    await next()
    await stage('shop')
    await next()
    await tap(112,250)
  }else{
    await next()
    await stage('origin')
    await tap(135,237)
    await shot('selected')
    await next()
    await stage('class')
    await tap(130,236)
    await tap(322,671)
    await stage('equipment')
    await next()
    await stage('background')
    await tap(119,240)
    await next()
    await stage('stats')
    await tap(88,234)
    await tap(53,174)
    if(revised){
      await tap(328,462)
      await tap(328,462)
      await tap(328,677)
      await shot('bonuses')
    }
    await next()
    await stage('shop')
    await tap(341,479)
    await shot('purchase')
    await back()
    await shot('return-stats')
    await next()
    await next()
    await tap(90,216)
  }
  const name=red?'Nova':'Elara'
  await page.keyboard.type(name,{delay:40})
  await stage('final')
  const savedKey='account:7:'+(red?'red-wizard:4':revised?'wizard:2':'wizard:1')
  const draft=async()=>page.evaluate(k=>new Promise((resolve,reject)=>{
    const db=indexedDB.open('dndshare-compose')
    db.onerror=()=>reject(db.error)
    db.onsuccess=()=>{
      const tx=db.result.transaction('records','readonly')
      const row=tx.objectStore('records').get(k)
      tx.oncomplete=()=>{db.result.close();resolve(JSON.parse(row.result??'null'))}
      tx.onerror=()=>reject(tx.error)
    }
  }),savedKey)
  const saved=await draft()
  assert.equal(saved?.name,name)
  if(red){
    assert.equal(saved.role,'rockerboy')
    assert.equal(saved.method,'streetrat')
    assert.equal(saved.rolls.length,1)
  }else{
    assert.equal(Object.keys(saved.assignments).length,6)
    assert.equal(saved.buyEquipment,true)
    assert.equal(saved.cart.length,1)
    assert.equal(saved.cart[0].item_id,9805)
    assert.equal(saved.selected.background,52)
    if(revised){
      assert.equal(saved.backgroundAsi.STR,2)
      assert.equal(saved.backgroundAsi.DEX,1)
    }
  }
  await tap(207,881)
  await page.waitForURL(url+'#/chars/preview',{timeout:5500})
  await shot('preview')
  assert.equal(created(),0)
  await tap(31,35)
  await page.waitForTimeout(1000)
  assert.deepEqual(await draft(),saved)
  const response=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===url+'api/chars',{timeout:8000})
  await next()
  const result=await response
  assert.ok(result.ok())
  const {uuid}=await result.json()
  await page.waitForURL(url+'#/char/'+uuid,{timeout:8500})
  await shot('created')
  const payload=result.request().postDataJSON()
  assert.equal(payload.templateId,red?3:1)
  assert.equal(payload.sourceVersionId,red?4:revised?2:1)
  const values=payload.data.values
  if(red){
    assert.equal(values.identity.handle,name)
    assert.equal(values.creation.complete,true)
    assert.equal(values.roles[0].key,saved.role)
    assert.deepEqual(values.creation.statRolls,saved.rolls)
    assert(values.inventory.entries.length>0)
  }else{
    assert.equal(values.name,name)
    assert.equal(values.race.id,50)
    assert.equal(values.classes[0].id,51)
    assert.equal(values.hp.current,10)
    const inventory=[...(values.weapon||[]),...(values.items?.equipped||[]),...(values.items?.sections||[]).flatMap(s=>s.items)]
    assert.ok(inventory.some(i=>i.item_id===9805),'Purchase missing from the created sheet')
    if(revised)assert(values.abilities_feats.some(item=>item.id===55))
  }
  assert.equal(await draft(),null)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture(prefix+'reopened',2300)
  assert.equal(created(),1)
  const stored=await (await page.request.get(url+'api/char/'+uuid)).json()
  assert.deepEqual(stored.data.values,values)
}
