// A disposable Android smoke profile and a loopback API. Device connectivity stays unchanged.
import assert from 'node:assert/strict'
import {execFile} from 'node:child_process'
import {mkdirSync,writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {promisify} from 'node:util'
import {fixtureApi} from './fixture-api.mjs'
import {fixtureServer} from './fixture-server.mjs'

const [serial,out]=process.argv.slice(2)
assert.match(serial,/^emulator-[0-9]+$/)
assert.ok(out)
const pkg='ru.dndshare.preview.smoke'
const adb=async(...args)=>(await promisify(execFile)(join(process.env.ANDROID_HOME,'platform-tools','adb'),
  ['-s',serial,...args],{windowsHide:true,timeout:90000,maxBuffer:4*1024*1024})).stdout
const shell=(...args)=>adb('shell',...args)
assert.match(await shell('getprop','ro.kernel.qemu'),/^1/)
assert.match(await shell('pm','path',pkg),/^package:/)
assert.match(await adb('reverse','--list'),/tcp:18645 tcp:18645/)
mkdirSync(out,{recursive:true})
const api=fixtureApi(true),calls=[]
let phase='warm',firstAttempt
const server=fixtureServer({handle(req,res){
  const path=new URL(req.url,'http://127.0.0.1').pathname
  const now=Date.now()
  if(phase==='reconnect')firstAttempt??=now
  const offline=phase==='offline'||(phase==='reconnect'&&now-firstAttempt<1600)
  calls.push({phase,path,method:req.method,offline,ms:now-(firstAttempt??now)})
  if(offline){req.socket.destroy();return}
  return api.handle(req,res)
}})
await new Promise((ok,fail)=>server.once('error',fail).listen(18645,'127.0.0.1',ok))
try{
  assert.match(await shell('pm','clear',pkg),/Success/)
  for(phase of ['warm','offline','reconnect']){
    await shell('am','force-stop',pkg)
    const log=await shell('am','instrument','-w','-r','-e','fixture','offline-delivery','-e','phase',phase,
      '-e','class','ru.dndshare.preview.OfflineDeliveryTest',pkg+'.test/androidx.test.runner.AndroidJUnitRunner')
    writeFileSync(join(out,phase+'.log'),log)
    assert.match(log,/OK \(1 test\)/)
  }
  const recovered=calls.filter(r=>r.phase==='reconnect'&&!r.offline)
  assert.ok(calls.some(r=>r.phase==='reconnect'&&r.offline))
  assert.ok(calls.filter(r=>r.offline).every(r=>r.path==='/api/user/checkAuth'&&r.method==='GET'))
  assert.equal(recovered[0].path,'/api/user/checkAuth')
  const writes=calls.filter(r=>r.method==='PATCH')
  assert.equal(writes.length,1)
  assert.equal(writes[0].path,'/api/char/night/data')
  assert.equal(writes[0].phase,'reconnect')
  assert.ok(writes[0].ms<15000)
  console.log('Authenticated before sending, one PATCH after',writes[0].ms,'ms')
}finally{
  writeFileSync(join(out,'requests.json'),JSON.stringify(calls,null,2))
  server.closeAllConnections()
  server.close()
}
