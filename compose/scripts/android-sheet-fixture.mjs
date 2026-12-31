import assert from 'node:assert/strict'
import {execFile} from 'node:child_process'
import {mkdirSync,writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {promisify} from 'node:util'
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

export async function sheetFixture(api,label,fixture,test,extra=[]){
  // A null API starts a new instrumentation process with the fixture server stopped.
  const server=api ? fixtureServer(api) : null
  if(server)await new Promise((ok,fail)=>server.once('error',fail).listen(18645,'127.0.0.1',ok))
  try{
    const log=await shell('am','instrument','-w','-r','-e','fixture',fixture,...extra,
      '-e','class','ru.dndshare.preview.'+test,pkg+'.test/androidx.test.runner.AndroidJUnitRunner')
    writeFileSync(join(out,'sheet-'+label+'.log'),log)
    assert.match(log,/OK \(1 test\)/)
  }finally{
    if(server){
      writeFileSync(join(out,'sheet-'+label+'.json'),JSON.stringify(api.requests,null,2))
      server.closeAllConnections()
      await new Promise(resolve=>server.close(resolve))
    }
  }
}
