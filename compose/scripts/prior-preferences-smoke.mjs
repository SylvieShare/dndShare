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
  const origin=new URL(page.url()).origin
  const collection=async(suffix,expected)=>{
    await page.goto('about:blank')
    const root=origin+'/#/handbook/objects/8?sourceVersionId=2'
    const reads=[]
    const inspect=req=>{
      const target=new URL(req.url())
      if(target.pathname==='/api/items' && target.searchParams.get('typeId')==='8')reads.push(target.searchParams.get('contentSourceIds'))
    }
    page.on('request',inspect)
    try{
      const first=page.waitForRequest(req=>new URL(req.url()).pathname==='/api/items',{timeout:15000})
      await page.goto(root+suffix)
      await first
      await page.waitForTimeout(650)
      assert.ok(reads.length>0 && reads.every(value=>value===expected),JSON.stringify({suffix,expected,reads}))
    }finally{page.off('request',inspect)}
  }
  await collection('','1')
  await capture('prior-collection-inherited')
  await page.mouse.click(125,215)
  await page.waitForURL(u=>u.hash.includes('item=50'),{timeout:8000})
  assert.equal(new URLSearchParams(new URL(page.url()).hash.split('?')[1]).get('contentSourceIds'),'1')
  await collection('&book=9','9')
  await check('[1]')
  await collection('&contentSourceIds=9,4','4,9')
  await check('[1]')
  await collection('','1')
  const cleared=page.waitForRequest(req=>{
    const target=new URL(req.url())
    return target.pathname==='/api/items' && target.searchParams.get('typeId')==='8' && !target.searchParams.has('contentSourceIds')
  },{timeout:8000})
  await page.mouse.click(55,151)
  await cleared
  await check('[]')
  await page.goto('about:blank')
  await page.goto(origin+'/#/handbook')
  await page.waitForSelector('canvas')
  await page.evaluate(()=>localStorage.setItem('dndshare.gameContext.sourceVersionId','4'))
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
  await collection('',null)
  await capture('prior-collection-cleared')
  await check('[]')
  assert.ok(!requests.some(r=>r.startsWith('PUT /account/game-context')))
}
