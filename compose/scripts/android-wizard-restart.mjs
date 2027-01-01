import {configureWizardLibrary,journeyFlags,checkDndCreation,wizardFixture} from './wizard-fixture.mjs'
import {redJourneys} from './android-red-journey.mjs'
import {readFileSync} from 'node:fs'
import {redFixture,normalizeRedDocument} from './red-fixture.mjs'
import {createsCharacter} from './wizard-requests.mjs'
// Only a disposable emulator with a fresh smoke install, never the public Preview package.
import assert from 'node:assert/strict'
import {execFile} from 'node:child_process'
import {promisify} from 'node:util'
import {join} from 'node:path'
import {once} from 'node:events'
import {fixtureApi} from './fixture-api.mjs'
import {fixtureServer} from './fixture-server.mjs'

const serial=process.argv[2]
assert.match(serial,/^emulator-[0-9]+$/)
const pkg='ru.dndshare.preview.smoke'
const runner=pkg+'.test/androidx.test.runner.AndroidJUnitRunner'
const adb=async (...args)=>(await promisify(execFile)(join(process.env.ANDROID_HOME,'platform-tools','adb'),
  ['-s',serial,...args],{timeout:args.includes('red-journey')||args.includes('dnd-journey')?150000:60000,windowsHide:true})).stdout.trim()
const shell=(...args)=>adb('shell',...args)
assert.equal(await shell('getprop','ro.kernel.qemu'),'1')
assert.ok((await shell('pm','list','instrumentation')).includes(runner+' (target='+pkg+')'))
assert.match(await adb('reverse','--list'),/tcp:18645 tcp:18645/)

let current,interrupt,scenario,heroes,journey
const dnd=process.argv[3]==='--dnd-journey'
const revised=process.argv[4]==='2024'
if(dnd)assert.ok(revised||process.argv[4]==='2014')
const alternative=process.argv.includes('--wizard-subclass')
const heritage=process.argv.includes('--wizard-heritage')
const magic=process.argv.includes('--wizard-magic')
const training=process.argv.includes('--wizard-training')
const scores=process.argv.includes('--wizard-scores')
if(alternative||heritage||magic||training||scores)assert.ok(dnd)
const flags=[...journeyFlags]
if(revised)flags.push('--edition-2024')
if(heritage)flags.push('--wizard-heritage')
if(magic)flags.push('--wizard-magic')
if(training)flags.push('--wizard-training')
if(alternative)flags.push('--wizard-subclass',...(revised?['--wizard-branches']:[]))
const api=fixtureApi(true,{configure(data){
  current=data.user
  heroes=data.heroes
  if(alternative||heritage||magic||training)wizardFixture(data,flags)
  else configureWizardLibrary(data)
}})
const items=redFixture()
const server=fixtureServer({handle(req,res){
  if(req.url==='/api/cyberpunk-red/catalogue' && req.method==='GET'){
    res.writeHead(200,{'Content-Type':'application/json'})
    return res.end(JSON.stringify({items}))
  }
  if(journey && req.url==='/api/test/red-journey' && req.method==='GET'){
    res.writeHead(200,{'Content-Type':'application/json','Cache-Control':'no-store'})
    return res.end(JSON.stringify(journey))
  }
  if(scenario && req.url==='/api/test/red-draft' && req.method==='GET'){
    res.writeHead(200,{'Content-Type':'application/json'})
    return res.end(JSON.stringify(scenario.draft))
  }
  const match=req.url.match(/^\/api\/test\/last-input\/(1|2|4)\/(\d+)$/)
  if(match && req.method==='POST' && interrupt && Number(match[1])===current.gameContext.sourceVersionId){
    interrupt(match[2])
    interrupt=null
    return
  }
  return api.handle(req,res)
}})
server.listen(18645,'127.0.0.1')
await once(server,'listening')
try {
  if(process.argv[3]==='--edition'){
    const result=await shell('am','instrument','-w','-e','class','ru.dndshare.preview.EditionPickerTest',
      '-e','fixture','edition',runner)
    assert.match(result,/OK \(1 test\)/,result)
    assert.equal(api.requests.filter(r=>r==='PUT /account/game-context').length,4)
    assert.ok(!api.requests.some(createsCharacter))
    console.log('Verified four Android edition choices, profile and activity recreation')
  }else if(process.argv[3]==='--wizard-ime'){
    for(const [id,version] of [[1,'2014'],[2,'2024'],[4,'RED']]){
      current.gameContext={sourceId:id===4?3:1,sourceName:id===4?'Cyberpunk':'DND5e',version,sourceVersionId:id}
      const result=await shell('am','instrument','-w','-e','class','ru.dndshare.preview.WizardImeTest',
        '-e','fixture','wizard-ime','-e','edition',String(id),runner)
      assert.match(result,/OK \(1 test\)/,result)
      assert.ok(!api.requests.some(createsCharacter))
      assert.ok(!api.requests.some(r=>/^GET \/char\/preview(?:[/?]|$)/.test(r)))
      console.log(version,'verified system Back during keyboard motion, preserved wizard and no creation')
    }
  }else if(dnd){
    const id=revised?2:1
    current.gameContext={sourceId:1,sourceName:'DND5e',version:process.argv[4],sourceVersionId:id}
    const before=new Set(heroes.keys())
    const result=await shell('am','instrument','-w','-e','class','ru.dndshare.preview.WizardJourneyTest#createBardFromEmptySlot',
      '-e','fixture','dnd-journey','-e','edition',String(id),'-e','alternative',String(alternative),'-e','heritage',String(heritage),'-e','magic',String(magic),'-e','training',String(training),'-e','scores',String(scores),runner)
    assert.match(result,/OK \(1 test\)/,result)
    const added=[...heroes.keys()].filter(k=>!before.has(k))
    assert.equal(added.length,1)
    assert.equal(api.requests.filter(createsCharacter).length,1)
    assert.ok(api.requests.some(r=>r.startsWith('PUT /chars/creation/')))
    checkDndCreation(heroes.get(added[0]).data.values,'Руна',revised,flags)
    console.log('Verified D&D',process.argv[4],'from a fresh slot on Android')
  }else if(process.argv[3]==='--red-journey'){
    current.gameContext={sourceId:3,sourceName:'Cyberpunk',version:'RED',sourceVersionId:4}
    await redJourneys({heroes,requests:api.requests,configure:plan=>{journey=plan},
      onlyRole:process.argv[4],onlyMethod:process.argv[5],
      run:()=>shell('am','instrument','-w','-e','class','ru.dndshare.preview.WizardJourneyTest#createFromEmptySlot',
        '-e','fixture','red-journey',runner)})
  }else if(process.argv.includes('--red-finish')){
    const matrix=JSON.parse(readFileSync(new URL('../rules/build/test-red/finish-matrix.json',import.meta.url)))
    current.gameContext={sourceId:3,sourceName:'Cyberpunk',version:'RED',sourceVersionId:4}
    for(const [role,method] of [['tech','complete'],['medtech','streetrat'],['netrunner','edgerunner']]){
      scenario=matrix.find(row=>row.draft.role===role && row.draft.method===method)
      assert.ok(scenario)
      const before=new Set(heroes.keys())
      const start=api.requests.length
      const result=await shell('am','instrument','-w','-e','class','ru.dndshare.preview.RedFinishTest',
        '-e','fixture','red-finish',runner)
      assert.match(result,/OK \(1 test\)/,result)
      const added=[...heroes.keys()].filter(key=>!before.has(key))
      assert.equal(added.length,1)
      const requests=api.requests.slice(start)
      assert.equal(requests.filter(createsCharacter).length,1)
      assert.ok(requests.some(r=>r.startsWith('PUT /chars/creation/')))
      assert.ok(requests.includes('GET /char/'+added[0]+'/sessions'))
      assert.deepEqual(normalizeRedDocument(heroes.get(added[0]).data),normalizeRedDocument(scenario.full))
      console.log('Verified Android preview, return and creation',role,method)
    }
  }else for(const [id,version] of [[1,'2014'],[2,'2024'],[4,'RED']]){
    current.gameContext={sourceId:id===4?3:1,sourceName:id===4?'Cyberpunk':'DND5e',version,sourceVersionId:id}
    const run=phase=>shell('am','instrument','-w','-e','class','ru.dndshare.preview.WizardRestartTest',
      '-e','fixture','wizard-restart','-e','edition',String(id),'-e','phase',phase,runner)
    const input=new Promise(resolve=>{interrupt=resolve})
    const execution=run('hold')
    const pid=await Promise.race([input,execution.then(output=>{throw Error(output)})])
    assert.equal(await shell('pidof',pkg),pid)
    await shell('am','force-stop',pkg)
    await execution
    await assert.rejects(shell('pidof',pkg),e=>e.code===1 && !e.stdout && !e.stderr)
    const result=await run('resume')
    assert.match(result,/OK \(1 test\)/,result)
    assert.ok(!api.requests.some(createsCharacter))
    console.log(version,'restored input and verified separate draft slots after stopping PID',pid)
  }
} finally {
  server.closeAllConnections()
  server.close()
}
