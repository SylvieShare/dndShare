// Precache the public application only. A navigation always prefers the current server,
// including on rollback. Private API requests never enter Cache Storage.
const group='dndshare-shell-'
const cacheId=group+self.bundle
const files=new Set(self.assets)
self.addEventListener('install',event=>{
  event.waitUntil((async()=>{
    const existing=await caches.has(cacheId)
    try {
      const cache=await caches.open(cacheId)
      await cache.addAll(self.assets)
      const page=await fetch('/index.html',{cache:'no-store'})
      if(!page.ok || !((await page.clone().text()).includes('/'+self.bundle+'/start.js')))throw Error('Release changed')
      await cache.put('/index.html',page)
    } catch (error) {
      // A rollout can change while the installation is streaming. Only discard this
      // attempt's new cache, never a previously active shell or another application's data.
      if(!existing)await caches.delete(cacheId)
      throw error
    }
  })())
})
self.addEventListener('activate',event=>{
  event.waitUntil((async()=>{
    for(const key of await caches.keys())if(key.startsWith(group)&&key!==cacheId)await caches.delete(key)
    await self.clients.claim()
  })())
})
self.addEventListener('fetch',event=>{
  const r=event.request,u=new URL(r.url)
  if(r.method!=='GET'||u.origin!==location.origin||r.headers.has('range'))return
  if(files.has(u.pathname)&&!u.search){
    event.respondWith(caches.open(cacheId).then(async c=>await c.match(r)||fetch(r)))
  }else if(!u.search && /^\/static\/compose-[0-9a-f]{24}\/[a-zA-Z0-9_./-]+$/.test(u.pathname)){
    // This controller can outlive a deployment. A newer document may need its
    // own lazy workers while activation waits for the older tabs to close.
    const cacheName=group+u.pathname.split('/').slice(1,3).join('/')
    event.respondWith((async()=>{
      try {
        if(await caches.match('/index.html',{cacheName})){
          const exact=await caches.match(r,{cacheName})
          if(exact)return exact
        }
      } catch {} // Cache eviction must not break an online tab.
      return fetch(r)
    })())
  }else if(r.mode==='navigate'&&/^\/(?:$|index\.html$|(?:char|chars|sessions|join|screen|map-screen|maps|music|account|admin|search|handbook|rules)(?:\/|$))/.test(u.pathname)){
    event.respondWith(fetch(r).catch(async()=>await (await caches.open(cacheId)).match('/index.html')||Response.error()))
  }
})
