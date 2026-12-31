import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

export function configureOfflineHandbook(data){
  configureOfflineCover(data)
  const icon = readFileSync(new URL('../shared/artwork/character_placeholder.png',import.meta.url))
  for(let id=9200;id<=9207;id++)data.uploads.set(id,icon)
  const word = (id,typeId,value,image) => ({id,typeId,value,iconImageUrl:'/api/storage/images/'+image})
  data.reviewSuggests = {
    1:[...data.glossary,word(25,1,'Торговый',9206)],
    16:['Сила','Ловкость','Телосложение','Интеллект','Мудрость','Харизма']
      .map((value,index)=>word(index+1,16,value,9200+index)),
  }
  data.spark.iconImageUrl='/api/storage/images/9207'
}

export function configureMultiBlockHandbook(data){
  configureOfflineHandbook(data)
  // Fit the HTTP limit (100) but require multiple local blocks (60).
  while(data.items.length<95){
    const id=800000+data.items.length
    data.items.push({...data.items[0],id,name:'Тестовый предмет '+id})
  }
}

function configureOfflineCover({types,items}){
  types.push({id:15,name:'Эффекты',countItems:2,fields:[
    {key:'stacking',name:'Наложение',type:'select',filter:true,options:[{value:'multiple',label:'Несколько экземпляров'}]},
  ]})
  const cover=items.find(item=>item.id===190)
  cover.data.stacking='multiple'
  cover.data.desc='Защита действует до первой атаки.'
}

// Use a real IndexedDB restart. The server still accepts the old cursor,
// so recovery cannot depend on an HTTP 409.
async function exerciseRecovery(page,url) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const snapshot=mode=>page.evaluate(async mode=>{
    const db=await new Promise((resolve,reject)=>{
      const request=indexedDB.open('dndshare-compose',1)
      request.onsuccess=()=>resolve(request.result)
      request.onerror=()=>reject(request.error)
    })
    try {
      return await new Promise((resolve,reject)=>{
        const store=db.transaction('records',mode?'readwrite':'readonly').objectStore('records')
        const key='account:7:library:1'
        const keys=store.getAllKeys(IDBKeyRange.bound(key+':block:',key+':block:~'))
        const head=store.get(key)
        let blocks
        head.onsuccess=()=>{
          const data=JSON.parse(head.result)
          const blockKey='account:7:'+data.blocks[0]
          blocks=data.blocks.map(id=>store.get('account:7:'+id))
          if(mode){
            if(mode==='damage')store.delete(blockKey)
            store.put(JSON.stringify({...data,checkedAt:1}),key)
          }
        }
        store.transaction.oncomplete=()=>resolve({head:JSON.parse(head.result),blocks:blocks.map(request=>request.result),keys:keys.result})
        store.transaction.onabort=()=>reject(store.transaction.error)
      })
    } finally {db.close()}
  },mode)
  const before=await snapshot('damage')
  assert.ok(before.blocks.length>1 && before.blocks.every(Boolean))
  const calls=[]
  const endpoint=url+'api/handbook/sync?**'
  const handle=async route=>{
    const params=new URL(route.request().url()).searchParams
    if(params.get('sourceId')!=='1')return route.fallback()
    const cursor=params.get('cursor')
    calls.push(cursor)
    if(!cursor)return route.fallback()
    return route.fulfill({json:{protocol:1,full:false,entries:[],hasMore:false,serverTime:'2026-01-02',
      visibleIds:before.blocks.flatMap(raw=>JSON.parse(raw).map(item=>item.id)),cursor}})
  }
  await page.route(endpoint,handle)
  try {
    await page.reload()
    await page.waitForSelector('canvas')
    let after
    for(let i=0;i<60;i++){
      after=await snapshot(false)
      if(after.blocks.every(Boolean))break
      await page.waitForTimeout(200)
    }
    assert.deepEqual(calls,[before.head.cursor,null])
    assert.notEqual(after.head.blocks[0],before.head.blocks[0])
    assert.deepEqual(after.blocks,before.blocks)
    assert.deepEqual(after.head.metadata,before.head.metadata)
  } finally {await page.unroute(endpoint,handle)}
  await competingTabs(page,endpoint,snapshot)
  await abortedPublication(page,snapshot)
}

// Both readers start with the same cursor. Release the older response only
// after the second tab has published and retired all previous blocks.
async function competingTabs(page,endpoint,snapshot){
  const slow=await page.context().newPage()
  const gate=Promise.withResolvers()
  const prior=await snapshot('expire')
  try {
    await slow.addInitScript(()=>{
      window.libraryChanges={created:[],removed:[]}
      for(const op of ['put','delete']){
        const original=IDBObjectStore.prototype[op]
        IDBObjectStore.prototype[op]=function(...args){
          const key=op==='put'?args[1]:args[0]?.lower??args[0]
          if(typeof key==='string' && key.startsWith('account:7:library:1:block:')){
            const list=op==='put'?window.libraryChanges.created:window.libraryChanges.removed
            this.transaction.addEventListener('complete',()=>list.push(key),{once:true})
          }
          return original.apply(this,args)
        }
      }
    })
    const forDnd=request=>{
      const u=new URL(request.url())
      return u.pathname==='/api/handbook/sync' && u.searchParams.get('sourceId')==='1'
    }
    await slow.route(endpoint,async route=>{
      if(forDnd(route.request()))await gate.promise
      await route.fallback()
    })
    const pending=slow.waitForRequest(forDnd,{timeout:15000})
    await slow.goto(page.url())
    await pending
    await page.reload()
    let winner
    for(let i=0;i<100;i++){
      winner=await snapshot()
      if(winner.head.blocks[0]!==prior.head.blocks[0] && winner.keys.length===winner.head.blocks.length)break
      await page.waitForTimeout(150)
    }
    assert.notEqual(winner.head.blocks[0],prior.head.blocks[0])
    gate.resolve()
    await slow.waitForFunction(count=>{
      const {created,removed}=window.libraryChanges
      return created.length>=count && created.every(key=>removed.includes(key))
    },winner.head.blocks.length,{timeout:12000})
    const after=await snapshot()
    assert.deepEqual(after.head,winner.head)
    assert.deepEqual(after.keys,winner.head.blocks.map(key=>'account:7:'+key).sort())
    assert.deepEqual(after.blocks,winner.blocks)
    console.log('Concurrent handbook publication kept only the winning blocks:',after.keys.length)
  } finally {
    gate.resolve()
    await slow.close()
    await page.bringToFront()
  }
}

// Force a real IndexedDB transaction abort after writing the new blocks.
// The quota-specific error on the second block is covered in HandbookPublicationTest.
async function abortedPublication(page,snapshot){
  await snapshot('expire')
  const original=await snapshot()
  const tab=await page.context().newPage()
  try {
    await tab.addInitScript(()=>{
      window.aborted=false
      window.cleaned=0
      const put=IDBObjectStore.prototype.put
      const remove=IDBObjectStore.prototype.delete
      IDBObjectStore.prototype.put=function(value,key){
        const result=put.apply(this,arguments)
        if(key==='account:7:library:1'){
          this.transaction.addEventListener('abort',()=>{window.aborted=true},{once:true})
          this.transaction.abort()
        }
        return result
      }
      IDBObjectStore.prototype.delete=function(range){
        if(range?.lower?.startsWith('account:7:library:1:block:'))
          this.transaction.addEventListener('complete',()=>window.cleaned++,{once:true})
        return remove.apply(this,arguments)
      }
    })
    await tab.goto(page.url())
    await tab.waitForFunction(count=>window.aborted && window.cleaned===count,original.keys.length,{timeout:15000})
    assert.deepEqual(await snapshot(),original)
    console.log('Aborted IndexedDB publication retained original snapshot and reclaimed new blocks')
  } finally {
    await tab.close()
    await page.bringToFront()
  }
}

export async function handbookOfflineSmoke(page, url, capture, requests) {
  const sources = [1, 2, 3]
  const icons = Array.from({length:7},(_,i)=>'/api/storage/images/'+(9200+i))
  const ready = () => page.evaluate(async ({ids,icons}) => {
    if (!(await indexedDB.databases()).some(db => db.name === 'dndshare-compose')) return false
    const db = await new Promise((resolve, reject) => {
      const opening = indexedDB.open('dndshare-compose', 1)
      opening.onsuccess = () => resolve(opening.result)
      opening.onerror = () => reject(opening.error)
    })
    try {
      if (!db.objectStoreNames.contains('records')) return false
      return await new Promise((resolve, reject) => {
        const records = db.transaction('records').objectStore('records')
        const snapshots = ids.map(id => records.get('account:7:library:' + id))
        const portraits = icons.map(url => records.get('account:7:art:v1:d:'+url))
        records.transaction.oncomplete = () => resolve(
          snapshots.every(row => JSON.parse(row.result || 'null')?.checkedAt) && portraits.every(row => row.result),
        )
        records.transaction.onerror = () => reject(records.transaction.error)
      })
    } finally { db.close() }
  }, {ids:sources,icons})
  for (let attempt = 0; attempt < 120 && !await ready(); attempt++) await page.waitForTimeout(250)
  assert.ok(await ready(), 'No complete offline snapshot for each system. Requests: ' + requests.join(', '))
  assert.equal(requests.filter(path => path === 'GET /handbook/sync').length, sources.length)
  assert.ok(!requests.includes('GET /suggest/1'))
  assert.ok(icons.every(icon=>requests.includes('GET '+icon.slice(4))))
  assert.ok(!requests.includes('GET /storage/images/9207'))

  await exerciseRecovery(page,url)

  const lateIcons = []
  await page.route('**/api/storage/images/**', route => {
    lateIcons.push(new URL(route.request().url()).pathname)
    return route.abort('internetdisconnected')
  })
  await page.goto(url + '#/char/hero')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('handbook-cold-sheet', 2200)
  assert.ok(!lateIcons.some(path=>icons.includes(path)), 'A cached dictionary icon was requested again')
  assert.ok(!lateIcons.includes('/api/storage/images/9207'), 'A spell image was preloaded outside the spell tab')
  await page.unroute('**/api/storage/images/**')

  const missing = []
  await page.route('**/api/**', route => {
    missing.push(new URL(route.request().url()).pathname)
    return route.abort('internetdisconnected')
  })
  await page.goto(url + '#/handbook/dictionary/1')
  await capture('handbook-offline-dictionary', 1500)
  assert.ok(!missing.includes('/api/suggest/1'))
  console.log('Automatic handbook downloads, disk-cached dictionary icons on a cold sheet and offline dictionary opening passed')
}
