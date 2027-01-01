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
  const response = await request(url, {...options, signal})
  // Compose Resources reads response.blob() and then blob.arrayBuffer().
  // On offline reload WebKit can lose access to that temporary blob URL.
  // Read the original body once. Keep the native Blob and hand its first
  // arrayBuffer consumer the already detached-from-network bytes.
  if (response?.ok && response.url?.includes('/composeResources/')) {
    response.blob = async () => {
      const bytes = await response.arrayBuffer()
      const blob = new Blob([bytes], {type: response.headers.get('content-type') || ''})
      Object.defineProperty(blob, 'arrayBuffer', {configurable: true, value: async () => {
        delete blob.arrayBuffer
        return bytes
      }})
      return blob
    }
  }
  return response
}

// Unqualified fetch calls include API writes. Preserve their original options,
// signals and retry policy. Only gate a new request during navigation.
async function network(url, options) {
  if (leaving) await leaving.ready
  if (lifetime.signal.aborted) throw lifetime.signal.reason
  return request(url, options)
}

module.exports = {read, network}
