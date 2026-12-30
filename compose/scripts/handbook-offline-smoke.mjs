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

function configureOfflineCover({types,items}){
  types.push({id:15,name:'Эффекты',countItems:2,fields:[
    {key:'stacking',name:'Наложение',type:'select',filter:true,options:[{value:'multiple',label:'Несколько экземпляров'}]},
  ]})
  const cover=items.find(item=>item.id===190)
  cover.data.stacking='multiple'
  cover.data.desc='Защита действует до первой атаки.'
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
