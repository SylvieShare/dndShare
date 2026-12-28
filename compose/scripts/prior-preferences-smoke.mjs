import assert from 'node:assert/strict'

export async function preferencesSmoke(page,capture,requests) {
  async function check(books) {
    await page.waitForFunction(async books=>{
      if(!(await indexedDB.databases()).some(db=>db.name==='dndshare-compose'))return false
      return new Promise((resolve,reject)=>{
        const open=indexedDB.open('dndshare-compose')
        open.onerror=()=>reject(open.error)
        open.onsuccess=()=>{
          const db=open.result
          const tx=db.transaction('records')
          const store=tx.objectStore('records')
          const edition=store.get('guest:edition'),selected=store.get('guest:handbook:books:2')
          tx.oncomplete=()=>{
            db.close()
            resolve(JSON.parse(edition.result??'null')?.sourceVersionId===2 && selected.result===books)
          }
          tx.onabort=()=>reject(tx.error)
        }
      })
    },books,{timeout:15000})
  }
  await check('[1]')
  await capture('prior-preferences')
  await page.evaluate(()=>new Promise((resolve,reject)=>{
    localStorage.setItem('dndshare.gameContext.sourceVersionId','4')
    const open=indexedDB.open('dndshare-compose')
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const tx=db.transaction('records','readwrite')
      tx.objectStore('records').put('[]','guest:handbook:books:2')
      tx.oncomplete=()=>{db.close();resolve()}
      tx.onabort=()=>reject(tx.error)
    }
  }))
  const versions=[]
  page.on('request',req=>{
    const url=new URL(req.url())
    if(url.pathname==='/api/item-types')versions.push(url.searchParams.get('sourceVersionId'))
  })
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('prior-preferences-explicit',1600)
  await check('[]')
  assert.ok(versions.includes('2') && !versions.includes('4'),JSON.stringify(versions))
  assert.equal(await page.evaluate(()=>localStorage.getItem('dndshare.handbook.contentSourceIds')),'[1,1,77]')
  assert.ok(!requests.some(r=>r.startsWith('PUT /account/game-context')))
}
