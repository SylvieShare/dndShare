// Keep the Wasm reader and Response in the same realm even as WebKit
// switches the WindowProxy to the next document. No global fetch override.
const request = globalThis.fetch.bind(globalThis)
const lifetime = new AbortController()
let leaving
function resume() {
  const wait = leaving
  if (!wait) return
  leaving = undefined
  clearTimeout(wait.timer)
  wait.resolve()
}

// WebKit rejects requests issued after beforeunload but before pagehide.
// A cancelled navigation or a download can leave this document in place.
globalThis.addEventListener('beforeunload', () => {
  if (leaving) return
  let resolve
  const ready = new Promise(done => { resolve = done })
  leaving = {ready, resolve, timer: setTimeout(resume, 1000)}
})
globalThis.addEventListener('pageshow', resume)
globalThis.addEventListener('pagehide', event => {
  if (event.persisted) return
  lifetime.abort()
  resume()
})

async function read(url, options) {
  if (leaving) await leaving.ready
  const parent = options?.signal
  const closing = lifetime.signal
  if (closing.aborted) throw closing.reason
  const signal = !parent ? closing : typeof AbortSignal.any === 'function'
    ? AbortSignal.any([parent, closing]) : parent
  return request(url, {...options, signal})
}

// Unqualified fetch calls include API writes. Preserve their original options,
// signals and retry policy. Only gate a new request during navigation.
async function network(url, options) {
  if (leaving) await leaving.ready
  if (lifetime.signal.aborted) throw lifetime.signal.reason
  return request(url, options)
}

module.exports = {read, network}
