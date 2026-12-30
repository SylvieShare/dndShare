import {createsCharacter} from './wizard-requests.mjs'
import assert from 'node:assert/strict'

export async function priorWizardSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const old='dndshare.red-create.v1'
  const destination='account:7:red-wizard:4'
  const source=JSON.stringify({stepKey:'lifepath',draft:{schemaVersion:2,role:'tech',method:'complete',
    name:'Искра',nativeLanguage:'Русский',homeArea:'Север',lifepath:{culture:'Порт'},
    roleChoices:{field:4,upgrade:2,fabrication:2,invention:0},skills:[
      {key:'language',rank:2,specialization:'Streetslang'},
      {key:'language',rank:4,specialization:'Русский'}],cart:[{key:'coat',count:2,pool:'fashion'}]}})
  await page.setViewportSize({width:390,height:915})
  await page.evaluate(()=>{
    window.readWrite=(dbName,key,value)=>new Promise((resolve,reject)=>{
      const open=indexedDB.open(dbName,1)
      open.onupgradeneeded=()=>open.result.createObjectStore('records')
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records','readwrite')
        const store=tx.objectStore('records')
        if(value!==undefined)store.put(value,key)
        const result=store.get(key)
        tx.oncomplete=()=>{db.close();resolve(result.result)}
        tx.onabort=()=>reject(tx.error)
      }
    })
  })
  const identity=id=>page.evaluate(id=>window.readWrite('dndshare-local','identity',
    {payload:{auth:true,user:{id}},expiresAt:Date.now()+86400000}),id)
  if(process.argv.includes('--wizard-media')){
    await identity(7)
    const {wizardMediaSmoke}=await import('./wizard-media-smoke.mjs')
    return wizardMediaSmoke(page,url,capture,requests)
  }
  const draft=async()=>JSON.parse(await page.evaluate(key=>window.readWrite('dndshare-compose',key),destination))
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const wizard=url+'#/chars/new?system=cyberpunk-red'
  await page.evaluate(async({old,source,destination})=>{
    localStorage.setItem(old,source)
    await window.readWrite('dndshare-compose',destination,JSON.stringify({name:'Лиса',role:'solo'}))
  },{old,source,destination})
  await identity(72)
  await page.goto(wizard)
  await capture('prior-wizard-foreign',1600)
  await tap(182,172)
  await tap(276,557)
  assert.equal((await draft()).name,'Лиса')
  await page.goto(url+'#/chars')
  await page.waitForTimeout(500)
  await identity(7)
  await page.goto(wizard)
  await capture('prior-wizard-offer',1400)
  await tap(182,172)
  await capture('prior-wizard-confirm',300)
  assert.equal((await draft()).name,'Лиса')
  await tap(195,563)
  assert.equal((await draft()).name,'Лиса')
  await tap(182,172)
  // Revoke the previous identity while confirmation is already open.
  await identity(72)
  await tap(279,558)
  await capture('prior-wizard-account-changed')
  assert.equal((await draft()).name,'Лиса')
  assert.equal(await page.evaluate(key=>localStorage.getItem(key),old),source)
  await page.goto(url+'#/chars')
  await page.waitForTimeout(500)
  await identity(7)
  await page.goto(wizard)
  await page.waitForTimeout(1500)
  await tap(182,172)
  await tap(279,558)
  await capture('prior-wizard-opened')
  const migrated=await draft()
  assert.equal(migrated.name,'Искра')
  assert.equal(migrated.role,'tech')
  assert.equal(migrated.step,1)
  assert.equal(migrated.life.culture,'Порт')
  assert.equal(migrated.skills.language,2)
  assert.equal(migrated.cart[0].count,2)
  assert.equal(migrated.roleChoices.field,4)
  // Verify replacement and immediate keyboard traversal against the saved record.
  // The alternate draft button occupies the row above the form.
  await tap(119,476)
  await page.keyboard.press('Control+a')
  await page.keyboard.insertText('Причал')
  await page.keyboard.press('Tab')
  const deadline=Date.now()+5000
  while((await draft()).home!=='Причал' && Date.now()<deadline)await page.waitForTimeout(100)
  assert.deepEqual(await draft(),{...migrated,home:'Причал'})
  await capture('prior-wizard-tab')
  assert.equal(await page.evaluate(key=>localStorage.getItem(key),old),source)
  await page.goto(url+'#/chars')
  await page.waitForTimeout(500)
  await page.goto(wizard)
  await page.waitForTimeout(1300)
  await tap(182,172)
  await capture('prior-wizard-alternate')
  await tap(284,544)
  assert.equal((await draft()).name,'Лиса')
  // Editing the Vue record after an import must not hide it behind the existing backup.
  const newer=JSON.parse(source)
  newer.draft.name='Север'
  newer.draft.lifepath.culture='Горы'
  const updated=JSON.stringify(newer)
  await page.goto(url+'#/chars')
  await page.waitForTimeout(500)
  await page.evaluate(({old,updated})=>localStorage.setItem(old,updated),{old,updated})
  await page.goto(wizard)
  await page.waitForTimeout(1500)
  await tap(182,172)
  await capture('prior-wizard-choices')
  await tap(137,396)
  await capture('prior-wizard-updated')
  assert.equal((await draft()).name,'Лиса')
  await tap(279,558)
  assert.equal((await draft()).name,'Север')
  assert.equal((await draft()).life.culture,'Горы')
  const backups=async()=>{
    const key='account:7:wizard-alternate:'+old+':red-wizard:4'
    const shelf=JSON.parse(await page.evaluate(key=>window.readWrite('dndshare-compose',key),key))
    return [shelf.previous,...shelf.older].map(raw=>JSON.parse(raw).name)
  }
  assert.deepEqual(await backups(),['Лиса','Искра'])
  await page.goto(url+'#/chars')
  await page.waitForTimeout(500)
  await page.goto(wizard)
  await page.waitForTimeout(1500)
  await tap(182,172)
  await capture('prior-wizard-backups')
  await tap(137,473)
  await capture('prior-wizard-restore-older')
  await tap(279,544)
  assert.deepEqual(await draft(),{...migrated,home:'Причал'})
  assert.deepEqual(await backups(),['Север','Лиса'])
  assert.equal(await page.evaluate(key=>localStorage.getItem(key),old),updated)
  const dnd='dnd-create-wizard-v2'
  const state={version:'2014',flowVersion:4,name:'Руна',step:4,race:{id:50},charClass:{id:51},background:{id:52},
    statMethod:'roll',rollPool:[14,14,12,10,9,8],scores:{STR:14,DEX:14,INT:12},persona:{traits:'В пути',
      portrait:{upload_id:41,url:'/portrait.webp'},icon:{upload_id:42,url:'/icon.webp'}}}
  await page.evaluate(({dnd,state})=>localStorage.setItem(dnd,JSON.stringify(state)),{dnd,state})
  const dndWizard=url+'#/chars/new?system=dnd5e'
  await page.goto(dndWizard)
  await capture('prior-wizard-dnd',1800)
  await tap(196,172)
  await capture('prior-wizard-dnd-confirm',400)
  await tap(279,558)
  await capture('prior-wizard-dnd-opened')
  const active=JSON.parse(await page.evaluate(()=>window.readWrite('dndshare-compose','account:7:wizard:1')))
  assert.equal(active.name,'Руна')
  assert.equal(active.step,4)
  assert.equal(active.selected.race,50)
  assert.equal(active.selected.charClass,51)
  assert.equal(active.selected.background,52)
  assert.equal(active.persona.traits,'В пути')
  assert.deepEqual(active.portraitUpload,{upload_id:41,url:'/api/storage/images/41'})
  assert.equal(active.iconUploadId,42)
  assert.ok(!JSON.stringify(active).includes('.webp'))
  assert.notEqual(active.assignments.STR,active.assignments.DEX)
  assert.deepEqual(active.priorTotals,state.rollPool)
  assert.equal(await page.evaluate(key=>localStorage.getItem(key),dnd),JSON.stringify(state))
  await page.goto(url+'#/chars')
  await page.waitForTimeout(500)
  const compact={version:'2024',flowVersion:4,name:'Север',step:1,statMethod:'pointbuy',scores:{INT:15},
    persona:{portrait:{upload_id:43},icon:{upload_id:44}}}
  await page.evaluate(value=>localStorage.setItem('dnd-create-compact-v1',JSON.stringify(value)),compact)
  await page.goto(dndWizard)
  await capture('prior-wizard-edition',1600)
  await tap(182,172)
  await capture('prior-wizard-compact',1500)
  await tap(182,172)
  await capture('prior-wizard-compact-confirm',350)
  await tap(279,558)
  await capture('prior-wizard-compact-saved')
  const revised=JSON.parse(await page.evaluate(()=>window.readWrite('dndshare-compose','account:7:wizard:2')))
  assert.equal(revised.version,'2024')
  assert.equal(revised.name,'Север')
  assert.equal(revised.method,'point')
  assert.equal(revised.scores.INT,15)
  assert.deepEqual(revised.portraitUpload,{upload_id:43,url:'/api/storage/images/43'})
  assert.equal(revised.iconUploadId,44)
  assert.equal(await page.evaluate(()=>localStorage.getItem('dnd-create-compact-v1')),JSON.stringify(compact))
  assert.deepEqual(JSON.parse(await page.evaluate(()=>window.readWrite('dndshare-compose','account:7:wizard:1'))),active)
  assert.ok(!requests.some(createsCharacter))
}
