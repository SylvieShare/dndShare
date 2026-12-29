// Installed smoke variant only. Public Preview never points at this loopback API.
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {mkdirSync,writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {setTimeout as delay} from 'node:timers/promises'
import {fixtureServer} from './fixture-server.mjs'
import {fixtureApi} from './fixture-api.mjs'

const [serial,out]=process.argv.slice(2)
assert.match(serial,/^emulator-[0-9]+$/)
assert.ok(out)
mkdirSync(out,{recursive:true})
const pkg='ru.dndshare.preview.smoke'
const adb=(...args)=>execFileSync(join(process.env.ANDROID_HOME,'platform-tools','adb'),['-s',serial,...args],
  {maxBuffer:12*1024*1024,timeout:25000,windowsHide:true})
const shell=(...args)=>adb('shell',...args).toString().trim()
assert.match(shell('pm','path',pkg),/^package:/)
assert.match(adb('reverse','--list').toString(),/tcp:18645 tcp:18645/)
const shot=name=>writeFileSync(join(out,name+'.png'),adb('exec-out','screencap','-p'))
const historyStream={connections:[]}
const {connections}=historyStream
const event=id=>({id,actorName:'Мирра',authorUserId:7,sessionOwnerUserId:7,authorIsSessionOwner:true,
  type:'chapter_started',action:'Глава №'+id,createdAt:'2026-12-15T10:01:00Z',data:{}})
const api=fixtureApi(true,{historyStream,chronicle:[event(91)]})
let revoked=false
const blocked=[]
const server=fixtureServer({handle(req,res){
  const path=new URL(req.url,'http://127.0.0.1').pathname
  if(revoked && (path==='/api/sessions/table/live'||path==='/api/sessions/table')){
    blocked.push(path)
    res.writeHead(403,{'Content-Type':'application/json','Cache-Control':'no-store'})
    res.end('{}')
    return
  }
  return api.handle(req,res)
}})
async function until(test,message,ms=18000){
  const limit=Date.now()+ms
  while(!test()&&Date.now()<limit)await delay(150)
  assert.ok(test(),message)
}
await new Promise((ok,fail)=>server.once('error',fail).listen(18645,'127.0.0.1',ok))
try{
  shell('am','force-stop',pkg)
  shell('am','start','-W','-a','android.intent.action.VIEW','-d','dndshare-preview://open/sessions/table?view=events',pkg)
  await until(()=>connections.length>0,'Missing first session stream',30000)
  await delay(2400)
  shot('first')
  assert.equal(connections.length,1)
  connections[0].send({events:[event(92)]})
  await delay(1200)
  connections[0].disconnect()
  await until(()=>connections.length>=2,'No reconnect after disconnect')
  assert.equal(connections[1].after,'92')
  connections[1].send({events:[event(93)]})
  await delay(1800)
  shot('reconnected')
  shell('input','keyevent','KEYCODE_HOME')
  await delay(1800)
  shot('background')
  await until(()=>connections[1].closed(),'Stopped Activity retained an HTTP stream',6500)
  const reads=api.requests.length
  await delay(3300)
  assert.equal(connections.length,2,'A fresh socket was created in background')
  assert.deepEqual(api.requests.slice(reads).filter(r=>r.endsWith('/sessions/table')),[])
  shell('am','start','-W','-n',pkg+'/ru.dndshare.preview.MainActivity')
  await until(()=>connections.length>=3,'No stream after foreground')
  assert.equal(connections[2].after,'93')
  connections[2].send({events:[event(94)]})
  await delay(2100)
  shot('resumed')
  assert.equal(connections.length,3)
  assert.deepEqual(api.requests.filter(r=>!r.startsWith('GET ')),[])
  shell('input','keyevent','KEYCODE_HOME')
  await until(()=>connections[2].closed(),'Second suspension did not close the socket')
  revoked=true
  shell('am','start','-W','-n',pkg+'/ru.dndshare.preview.MainActivity')
  await until(()=>blocked.includes('/api/sessions/table'),'Missing access confirmation')
  await delay(3500)
  shot('revoked')
  assert.equal(connections.length,3)
  assert.equal(blocked.filter(path=>path.endsWith('/live')).length,1)
  assert.deepEqual(api.requests.filter(r=>!r.startsWith('GET ')),[])
  console.log('Android reconnect, background/resume and revocation passed',serial)
}finally{
  const log={blocked,cursors:connections.map(c=>c.after),closed:connections.map(c=>c.closed()),requests:api.requests}
  writeFileSync(join(out,'session.json'),JSON.stringify(log,null,2))
  console.log(log.cursors,log.closed)
  server.closeAllConnections()
  server.close()
  shell('am','force-stop',pkg)
}
