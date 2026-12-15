import assert from 'node:assert/strict'

// Both editors are backed by the same local account and IndexedDB.
// Exercise the permissions and the revision at the network boundary.
export async function mapPeers(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const target=url+'#/maps/editor/library'
  const other=await page.context().newPage()
  const errors=[]
  other.on('pageerror',error=>errors.push(error.message))
  await other.route('**/*',route=>route.request().url().startsWith(url)?route.continue():route.abort())
  const sent=()=>requests.filter(s=>s==='PATCH /maps/library').length
  const get=async()=>await (await page.request.get(url+'api/maps/library')).json()
  const read=async client=>client.evaluate(async()=>{
    const db=await new Promise((ok,fail)=>{
      const req=indexedDB.open('dndshare-compose')
      req.onsuccess=()=>ok(req.result)
      req.onerror=()=>fail(req.error)
    })
    try {
      const t=db.transaction('records','readonly')
      const get=key=>new Promise((ok,fail)=>{
        const req=t.objectStore('records').get('account:7:'+key)
        req.onsuccess=()=>ok(JSON.parse(req.result??'null'))
        req.onerror=()=>fail(req.error)
      })
      const [doc,ids,auto]=await Promise.all([get('map:library'),get('map-drafts'),get('map-autosave:library')])
      return {revision:doc?.draft?.remote?.revision,title:doc?.title,pending:ids?.includes('library')??false,
        count:doc?.draft?.edits?.length??0,sending:!!doc?.sending,auto:!!auto}
    } finally {db.close()}
  })
  const check=async(client,expected)=>{
    let actual
    for(let i=0;i<50;i++){
      actual=await read(client)
      if(Object.entries(expected).every(([key,v])=>v===actual[key]))return
      await client.waitForTimeout(100)
    }
    assert.fail(JSON.stringify({expected,actual}))
  }
  async function tap(client,x,y,settle=490){
    await client.mouse.click(x,y,{delay:75})
    await client.waitForTimeout(settle)
  }
  async function open(client) {
    await client.setViewportSize({width:390,height:915})
    await client.goto(target)
    await client.reload()
    await client.waitForSelector('canvas')
    await client.waitForTimeout(1720)
  }
  async function changeSetting(client,on){
    await tap(client,39,542)
    await tap(client,300,328)
    await check(client,{auto:on})
    await client.keyboard.press('Escape')
    await client.waitForTimeout(490)
  }
  async function title(value) {
    await tap(page,144,31)
    await tap(page,135,445)
    await page.keyboard.press('Control+a')
    await page.keyboard.type(value,{delay:40})
    await tap(page,280,517,300)
    await check(page,{title:value,pending:true,sending:false})
  }
  const first=await get()
  const start=sent()
  try {
    await open(page)
    await changeSetting(page,true)
    await title('Wave A')
    await tap(page,303,32)
    await open(other)
    await check(other,{auto:true,title:'Wave A',pending:true})
    await changeSetting(other,false)
    await page.bringToFront()
    await page.keyboard.press('Escape')
    await capture('map-peer-paused',2950)
    await check(page,{auto:false,title:'Wave A',pending:true,sending:false})
    assert.equal(sent(),start)
    await title('Wave B')
    await check(other,{title:'Wave B',revision:first.revision})
    await other.bringToFront()
    await tap(other,255,31,1350)
    await check(other,{auto:false,title:'Wave B',pending:true,sending:false})
    assert.equal(sent(),start)
    assert.equal((await get()).name,first.name)
    await open(other)
    await tap(other,255,31)
    await check(other,{title:'Wave B',pending:false,sending:false,revision:first.revision+1})
    assert.equal(sent(),start+1)
    const result=await get()
    assert.equal(result.name,'Wave B')
    assert.deepEqual(result.document,first.document)
    await page.bringToFront()
    await open(page)
    await check(page,{title:'Wave B',pending:false,revision:first.revision+1})
    await capture('map-peer-reopened',260)
    assert.deepEqual(errors,[])
  } finally {await other.close()}
}
