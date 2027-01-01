import {spawn,execFileSync} from 'node:child_process'
import {once} from 'node:events'
import {createInterface} from 'node:readline'
import {mkdtempSync,rmSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import http from 'node:http'

// Keep routing, immutable assets, cache headers and retirement identical to production.
export async function browserHost(root,output,timeoutSeconds=300,{standalone=false}={}) {
  const temp=mkdtempSync(join(tmpdir(),'dndshare-host-'))
  const binary=join(temp,process.platform==='win32'?'site.test.exe':'site.test')
  let child,exit
  async function close(){
    try {
      if(child){
        child.stdin.end()
        const [code]=await exit
        if(code!==0)throw Error('Release test server failed: '+code)
      }
    } finally {rmSync(temp,{recursive:true,force:true})}
  }
  try {
    execFileSync('go',['test','-c','-o',binary,'./internal/web'],{cwd:root,stdio:'inherit'})
    child=spawn(binary,['-test.run=^TestBrowserReleaseHarness$','-test.timeout='+timeoutSeconds+'s'],{
      cwd:root,env:{...process.env,DND_TEST_RELEASE_ROOT:output,DND_TEST_RELEASE_SCOPE:standalone?'standalone':''},stdio:['pipe','pipe','inherit']})
    exit=once(child,'exit')
    const lines=createInterface({input:child.stdout})
    const first=await Promise.race([once(lines,'line'),exit])
    if(!/^http:\/\/127\.0\.0\.1:\d+$/.test(first[0])) throw Error('Unexpected release test server: '+first[0])
    const address=new URL(first[0])
    lines.on('line',line=>{if(line!=='PASS')console.log(line)})
    function serve(req,res,client,host){
      const upstream=http.request({hostname:address.hostname,port:address.port,path:req.url,method:req.method,
        headers:{...req.headers,host,'x-release-fixture':client}},reply=>{
        res.writeHead(reply.statusCode,reply.headers)
        reply.pipe(res)
      })
      upstream.on('error',()=>{if(!res.headersSent)res.writeHead(502);res.end()})
      res.on('close',()=>upstream.destroy())
      req.pipe(upstream)
    }
    return {serve,close}
  } catch(error) {
    await close()
    throw error
  }
}
