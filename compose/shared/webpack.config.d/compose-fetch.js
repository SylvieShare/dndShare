// Capture window.fetch at module initialization. WebKit can replace the
// WindowProxy target while the previous Wasm module still requests resources.
// ProvidePlugin keeps the binding local to this bundle, without patching globals.
{
  const {ProvidePlugin} = require('webpack')
  const path = require('path')
  const fetchModule = path.resolve(config.output.path, '../../../../webpack/document-fetch.cjs')
  config.plugins.push(new ProvidePlugin({
    'window.fetch': [fetchModule, 'read'],
    fetch: [fetchModule, 'network'],
  }))
}
