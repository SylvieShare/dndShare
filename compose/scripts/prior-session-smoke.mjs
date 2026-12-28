import assert from 'node:assert/strict'

export async function priorSessionSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  const key='account:7:world-position:table'
  const view='dnd-share:session-primary-view:v1:table'
  const session='#/sessions/table'
  await page.evaluate(({view,session})=>new Promise((resolve,reject)=>{
    localStorage.setItem(view,'npcs')
    localStorage.setItem('dnd-share:session-location-tree:v1:table','[41,42,-3]')
    localStorage.setItem('dnd-share:session-entity-history:v1:table',
      JSON.stringify([{type:'location',id:41,title:'do-not-copy'}]))
    history.replaceState(null,'',session)
    const open=indexedDB.open('dndshare-local',1)
    open.onupgradeneeded=()=>open.result.createObjectStore('records')
    open.onerror=()=>reject(open.error)
    open.onsuccess=()=>{
      const db=open.result
      const tx=db.transaction('records','readwrite')
      tx.objectStore('records').put({payload:{auth:true,user:{id:7}},expiresAt:Date.now()+60000},'identity')
      tx.oncomplete=()=>{db.close();resolve()}
      tx.onabort=()=>reject(tx.error)
    }
  }),{view,session})
  async function position() {
    return page.evaluate(key=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-compose',1)
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records')
        const get=tx.objectStore('records').get(key)
        tx.oncomplete=()=>{db.close();resolve(JSON.parse(get.result??'null'))}
        tx.onabort=()=>reject(tx.error)
      }
    }),key)
  }
  async function enter(route,name) {
    await page.evaluate(route=>history.replaceState(null,'',route),route)
    await page.reload()
    await page.waitForSelector('canvas')
    await capture(name,2100)
    return position()
  }
  const saved=await enter(session,'prior-session-world')
  assert.equal(saved?.section,'Npc',JSON.stringify(saved))
  assert.equal(saved.focus?.kind,'Npc')
  assert.deepEqual(saved.trail,[{kind:'Location',id:41}])
  assert.deepEqual(saved.expanded,[41,42])
  assert.ok(!JSON.stringify(saved).includes('do-not-copy'))
  const next=await enter(session+'?view=events','prior-session-link')
  assert.equal(next.primary,'events')
  const reopened=await enter(session,'prior-session-reopen')
  assert.equal(reopened.primary,'events')
  assert.equal(await page.evaluate(view=>localStorage.getItem(view),view),'npcs')
  assert.ok(!requests.some(r=>r.startsWith('PATCH /sessions/table')))
}
