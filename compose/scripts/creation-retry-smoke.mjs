import assert from 'node:assert/strict'
import {createdResource,creationResponse} from './creation-requests.mjs'

// Lose the acknowledgement after the server committed. Reloading drops every in-memory submission.
export async function creationRetrySmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(540)}
  const draft=kind=>page.evaluate(async kind=>{
    const db=await new Promise((ok,fail)=>{
      const r=indexedDB.open('dndshare-compose')
      r.onsuccess=()=>ok(r.result)
      r.onerror=()=>fail(r.error)
    })
    try {
      return await new Promise((ok,fail)=>{
        const tx=db.transaction('records')
        const r=tx.objectStore('records').openCursor()
        r.onerror=()=>fail(r.error)
        r.onsuccess=()=>{
          const row=r.result
          if(!row)return ok(null)
          if(row.key.startsWith('account:7:form:'+kind+':')&&row.key.endsWith(':new'))return ok(JSON.parse(row.value))
          row.continue()
        }
      })
    } finally {db.close()}
  },kind)
  for(const [kind,path,resource,field,y,name] of [
    ['word','handbook/dictionary/1','suggest/1','value',388,'Replay language'],
    ['item','handbook/objects/8','items','name',580,'Replay origin'],
  ]){
    const address=url+'#/'+path
    async function open(){
      await page.reload()
      await page.waitForSelector('canvas')
      await page.waitForTimeout(1700)
      await tap(346,92)
      await page.waitForTimeout(500)
    }
    await page.goto(address)
    await open()
    await tap(105,y)
    await page.keyboard.type(name,{delay:35})
    const lost=Promise.withResolvers()
    const pattern=url+'api/handbook/creations/*/'+resource
    await page.route(pattern,async route=>{
      try{
        const saved=await draft(kind)
        const response=await route.fetch()
        assert.ok(response.ok())
        const row=await response.json()
        assert.equal(row[field],name)
        const key=route.request().url().split('/creations/')[1].split('/')[0]
        assert.equal(saved.creationId,key)
        assert.equal(saved.fields[field],name)
        await route.abort('internetdisconnected')
        lost.resolve({key,id:row.id,body:route.request().postData()})
      }catch(error){lost.reject(error)}
    },{times:1})
    await tap(318,881)
    let timer
    const receipt=await Promise.race([lost.promise,new Promise((_,fail)=>{
      timer=setTimeout(()=>fail(Error('No committed '+kind)),10000)
    })]).finally(()=>clearTimeout(timer))
    await capture('receipt-'+kind+'-interrupted')
    assert.equal(page.url(),address)
    await open()
    await capture('receipt-'+kind+'-restored')
    const retry=page.waitForResponse(r=>creationResponse(r,url,resource),{timeout:10000})
    await tap(318,881)
    const result=await retry
    assert.ok(result.ok())
    assert.equal(result.url(),url+'api/handbook/creations/'+receipt.key+'/'+resource)
    assert.equal(result.request().postData(),receipt.body)
    assert.equal((await result.json()).id,receipt.id)
    await capture('receipt-'+kind+'-saved')
    assert.equal(await draft(kind),null)
    assert.equal(requests.filter(r=>createdResource(r)===resource).length,2)
    const rows=await (await page.request.get(url+'api/'+(kind==='item'?'items?typeId=8':resource))).json()
    assert.equal(rows.items.filter(r=>r[field]===name).length,1)
  }
  assert.ok(!requests.some(r=>r==='POST /items'||r==='POST /suggest/1'))
  console.log('Both creations recovered across reload without duplicate rows')
}
