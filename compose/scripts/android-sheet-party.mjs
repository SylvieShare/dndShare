import assert from 'node:assert/strict'
import {execFile} from 'node:child_process'
import {mkdirSync,writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {promisify} from 'node:util'
import {configureNoteRoll} from './rich-roll-smoke.mjs'
import {configurePartySheet} from './fixture-party.mjs'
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
const notes=process.argv.includes('--notes')
for(const kind of (notes?['v20','red']:['v20','red','dnd'])){
  const api=fixtureApi(true,{configure:data=>{
    configurePartySheet(data,kind==='red'?data.runner:kind==='v20'?data.heroes.get('night'):null)
    data.playerSheet=true
    if(notes)configureNoteRoll(data,kind)
  }})
  const server=fixtureServer(api)
  await new Promise((ok,fail)=>server.once('error',fail).listen(18645,'127.0.0.1',ok))
  try{
    const log=await shell('am','instrument','-w','-r','-e','fixture',(notes?'note-':'party-')+kind,
      '-e','rotate',String(process.argv.includes('--rotate')),
      '-e','class',notes?'ru.dndshare.preview.DescriptionRollTest#personalFormulaSharesOnlyAfterConsent':
        'ru.dndshare.preview.SheetPartyTest',pkg+'.test/androidx.test.runner.AndroidJUnitRunner')
    writeFileSync(join(out,'sheet-'+kind+'.log'),log)
    assert.match(log,/OK \(1 test\)/)
    assert.ok(api.requests.includes('GET /char/hero/interactions'))
    assert.ok(api.requests.includes('GET /sessions/table/live'))
    if(notes)assert.equal(api.requests.filter(r=>r==='POST /sessions/table/events').length,1)
    else assert.ok(api.requests.includes('GET /sessions/table'))
    assert.ok(api.requests.every(request=>!request.startsWith('PATCH /char/hero/data')))
    console.log(notes?'Shared personal formula once':'Sheet menu after recreation and session navigation verified',kind)
  }finally{
    writeFileSync(join(out,'sheet-'+kind+'.json'),JSON.stringify(api.requests,null,2))
    server.closeAllConnections()
    await new Promise(resolve=>server.close(resolve))
  }
}
