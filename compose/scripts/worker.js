// The build prepends a content hash and an allowlist containing the executable and bundled artwork.
const namespace = 'dndshare-preview-' + self.registration.scope + '-'
const cacheId = namespace + self.version
const assets = new Set(self.files.map(name => new URL(name, self.registration.scope).href))
const entry = new URL('./index.html', self.registration.scope).href

self.addEventListener('install', event => {
    event.waitUntil(caches.open(cacheId).then(cache => cache.addAll([...assets])))
})

self.addEventListener('activate', event => {
    event.waitUntil(caches.keys().then(keys => Promise.all(
        keys.filter(key => key.startsWith(namespace) && key !== cacheId).map(key => caches.delete(key))
    )).then(() => self.clients.claim()))
})

self.addEventListener('fetch', event => {
    const { request } = event
    if (request.method !== 'GET') return
    const url = new URL(request.url)
    if (url.pathname.startsWith('/api/')) return
    url.hash = ''
    const address = request.mode === 'navigate' && url.href === self.registration.scope ? entry : url.href
    if (!assets.has(address)) return
    event.respondWith(caches.open(cacheId).then(async cache => (await cache.match(address)) || fetch(request)))
})
