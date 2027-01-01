// Precache the public application only. A navigation always prefers the current server,
// including on rollback. Private API requests never enter Cache Storage.
const group='dndshare-shell-'
const cacheId=group+self.bundle
const files=new Set(self.assets)
const entry='/index.html'
const checksums=new Map([...self.assets,entry].map((path,i)=>[path,self.integrity[i]]))
async function verify(path,bytes){
  const hash=new Uint8Array(await crypto.subtle.digest('SHA-256',bytes))
  if(checksums.get(path)!=='sha256-'+btoa(String.fromCharCode(...hash)))
    throw Error('Release content mismatch: '+path)
}
// Chromium can reject a large network-backed response while moving it into
// persistent Cache Storage. Read one module at a time, keeping HTTP caching
// enabled so a module already downloaded by the page need not be fetched twice.
async function cacheModule(cache,path){
  const response=await fetch(path,{redirect:'error'})
  if(response.status!==200 || response.headers.get('content-type')?.split(';')[0].trim()!=='application/wasm')
    throw Error('Missing Wasm module: '+path)
  const bytes=await response.arrayBuffer()
  const magic=new Uint8Array(bytes,0,Math.min(4,bytes.byteLength))
  if(magic[0]!==0 || magic[1]!==97 || magic[2]!==115 || magic[3]!==109)
    throw Error('Invalid Wasm module: '+path)
  await verify(path,bytes)
  // Fetch decoded the body. Never replay the wire encoding or compressed size.
  const headers=new Headers(response.headers)
  headers.delete('content-encoding')
  headers.delete('content-length')
  await cache.put(path,new Response(bytes,{headers}))
}

self.addEventListener('install',event=>{
  event.waitUntil((async()=>{
    const existing=await caches.has(cacheId)
    try {
      const cache=await caches.open(cacheId)
      for(const path of files)if(path.endsWith('.wasm'))await cacheModule(cache,path)
      await cache.addAll(self.assets.filter(path=>!path.endsWith('.wasm')).map(path=>{
        const integrity=checksums.get(path)
        if(!integrity)throw Error('Missing integrity: '+path)
        return new Request(new URL(path,location.origin),{integrity,redirect:'error'})
      }))
      const page=await fetch(entry,{cache:'no-store',redirect:'error'})
      if(page.status!==200)throw Error('Release changed')
      await verify(entry,await page.clone().arrayBuffer())
      await cache.put(entry,page)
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
