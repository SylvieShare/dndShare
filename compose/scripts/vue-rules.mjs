import path from 'node:path'
import {fileURLToPath,pathToFileURL} from 'node:url'
export const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../..')
const frontend=path.join(root,'frontend')
const {createServer}=await import(pathToFileURL(path.join(frontend,'node_modules/vite/dist/node/index.js')).href)
export const openRuleServer=()=>createServer({
  root:frontend,configFile:false,envFile:false,appType:'custom',logLevel:'error',
  cacheDir:path.join(root,'compose/build/vite-compare'),
  optimizeDeps:{noDiscovery:true,include:[]},
  server:{middlewareMode:true,hmr:false,watch:null},
  resolve:{alias:{'@':path.join(frontend,'src')}}
})
