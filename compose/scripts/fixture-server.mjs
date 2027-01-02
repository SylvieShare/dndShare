import fs from 'node:fs'
import http from 'node:http'
import path from 'node:path'
import {fileURLToPath} from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const dist = process.argv.includes('--dev') ? path.join(root,'build/ui-dev')
  : path.resolve(root,process.env.DND_TEST_COMPOSE_DIST || 'shared/build/dist/wasmJs/productionExecutable')
const types = {'.js':'application/javascript','.html':'text/html','.wasm':'application/wasm','.xml':'application/xml',
  '.ttf':'font/ttf','.webp':'image/webp','.json':'application/json'}

export function fixtureServer(api,{deferAsset,spaEntries=[]}={}){
  return http.createServer((req,res)=>{
    if(req.url.startsWith('/api/')) return api.handle(req,res)
    const pathname=req.url.split('?')[0]
    const spaEntry=spaEntries.includes(pathname)
    const filename=path.resolve(dist,'.'+(req.url==='/' || spaEntry?'/index.html':pathname))
    if (!filename.startsWith(dist+path.sep) || !fs.existsSync(filename) || !fs.statSync(filename).isFile()) return res.writeHead(404).end()
    res.setHeader('content-type',types[path.extname(filename)]||'application/octet-stream')
    const send=()=>{
      if(res.destroyed)return
      if(spaEntry){
        const html=fs.readFileSync(filename,'utf8').replace('<head>','<head><base href="/">')
        res.end(html)
      }else fs.createReadStream(filename).pipe(res)
    }
    if(deferAsset)deferAsset(req.url,res,send)
    else send()
  })
}
