// Installed smoke variant on a disposable emulator. No public endpoints or real accounts.
import {configureStatMenu} from './fixture-stat.mjs'
import assert from 'node:assert/strict'
import {execFile} from 'node:child_process'
import {mkdirSync,readFileSync,writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {promisify} from 'node:util'
import {fixtureApi} from './fixture-api.mjs'
import {fixtureServer} from './fixture-server.mjs'

const args=process.argv.slice(2)
const weapons=args.includes('--weapons')
const longMenu=args.includes('--long-menu')
const positional=args.filter(arg=>!['--weapons','--long-menu'].includes(arg))
assert.ok(positional.length<=4 && !positional.some(arg=>arg.startsWith('--')))
const [serial,out,repeats='3',snapshot]=positional
assert.match(serial,/^emulator-[0-9]+$/)
assert.ok(out && Number.isSafeInteger(Number(repeats)) && Number(repeats)>0)
const pkg='ru.dndshare.preview.smoke'
const adb=async(...args)=>(await promisify(execFile)(join(process.env.ANDROID_HOME,'platform-tools','adb'),
  ['-s',serial,...args],{timeout:120000,windowsHide:true,maxBuffer:4*1024*1024})).stdout
const shell=(...args)=>adb('shell',...args)
assert.match(await shell('getprop','ro.kernel.qemu'),/^1/)
assert.match(await shell('pm','path',pkg),/^package:/)
assert.match(await adb('reverse','--list'),/tcp:18645 tcp:18645/)
mkdirSync(out,{recursive:true})
const write=(name,data)=>writeFileSync(join(out,name),JSON.stringify(data,null,2))
const results=[]
let phase,records,started
const calls=[]
const api=fixtureApi(true,{configure(data){
  records=data.items
  if(longMenu) configureStatMenu(data)
}})
const original=records.length
if(snapshot){
  const {items,types}=JSON.parse(readFileSync(snapshot,'utf8'))
  const kinds=new Set(types.filter(t=>t.sourceId===1).map(t=>t.id))
  const used=new Set(records.map(r=>r.id))
  const extra=items.filter(i=>kinds.has(i.typeId)&&!i.hidden&&!used.has(i.id)).map(i=>({
    id:i.id,typeId:i.typeId,name:i.name,nameEn:i.nameEn,data:i.data,compatibility:i.compatibility,
    contentSources:i.contentSources,changedAt:i.changedAt,
  }))
  assert.ok(extra.length>0)
  records=records.concat(extra)
}
const visibleIds=records.map(i=>i.id)
assert.equal(new Set(visibleIds).size,records.length)
const server=fixtureServer({handle(req,res){
  const url=new URL(req.url,'http://127.0.0.1')
  calls.push({ms:Date.now()-started,method:req.method,path:url.pathname})
  if(phase==='offline'){req.socket.destroy();return}
  if(snapshot && url.pathname==='/api/handbook/sync' && url.searchParams.get('sourceId')==='1'){
    const offset=Number(url.searchParams.get('cursor')||0)
    const end=offset+100
    const entries=records.slice(offset,end).map(item=>({item,id:item.id,changedAt:'2026-01-01',revision:1,deleted:false}))
    res.writeHead(200,{'Content-Type':'application/json','Cache-Control':'no-store'})
    res.end(JSON.stringify({protocol:1,full:true,hasMore:end<records.length,serverTime:'2026-01-01',entries,
      ...(offset===0?{metadata:{}}:{}),...(end<records.length?{nextCursor:String(end)}:{cursor:String(records.length),visibleIds})}))
    return
  }
  return api.handle(req,res)
}})
await new Promise((ok,fail)=>server.once('error',fail).listen(18645,'127.0.0.1',ok))
try{
  for(let n=1;n<=Number(repeats);n++){
    assert.match(await shell('pm','clear',pkg),/Success/)
    for(phase of ['empty','cached','offline']){
      await shell('am','force-stop',pkg)
      calls.length=0
      started=Date.now()
      const log=await shell('am','instrument','-w','-r','-e','measure','startup','-e','phase',phase,
        '-e','weapons',String(weapons),
        '-e','records',String(records.length),'-e','longMenu',String(longMenu),'-e','class','ru.dndshare.preview.StartupTimingTest',
        pkg+'.test/androidx.test.runner.AndroidJUnitRunner')
      const name=n+'-'+phase
      writeFileSync(join(out,name+'.log'),log)
      write(name+'-requests.json',calls)
      assert.match(log,/OK \(1 test\)/)
      const match=log.match(/startupMetrics=(\w+),(\d+),(\d+),(\d+),(\d+)/)
      assert.equal(match?.[1],phase)
      const [list,sheet,menu,size]=match.slice(2).map(Number)
      assert.equal(size,records.length)
      assert.equal(calls.filter(r=>r.path==='/api/user/checkAuth').length,1)
      if(phase==='offline'){
        // Client.workspace routes every subsequent read to local storage.
        assert.deepEqual(calls.map(r=>r.path),['/api/user/checkAuth'])
      }else{
        assert.equal(calls.filter(r=>r.path==='/api/sources').length,1)
        assert.ok(calls.some(r=>r.path==='/api/char/hero'))
      }
      assert.deepEqual(calls.filter(r=>r.method!=='GET'),[])
      const timing=log.match(/menuMetrics=(\d+),(-?\d+),(\d+)/)
      const metrics={}
      if(timing){
        const [prepare,focus,confirm]=timing.slice(1).map(Number)
        assert.equal(prepare+confirm,menu)
        Object.assign(metrics,{prepare,focus:focus<0?null:focus,confirm})
      }
      if(weapons){
        assert.ok(!calls.some(r=>r.path==='/api/char/hero/concentration'),
          'Swiping to weapons must not load the spellbook concentration')
        const swipe=log.match(/weaponMetrics=(\d+),(\d+),(\d+)/)
        assert.ok(swipe)
        const [duration,longest,frames]=swipe.slice(1).map(Number)
        assert.ok(frames>0)
        Object.assign(metrics,{duration,longest,frames})
      }
      results.push({n,phase,list,sheet,menu,records:size,original,longMenu,...metrics})
      write('results.json',results)
      console.log(name,list,sheet,menu,size)
    }
  }
  const median=values=>{
    const sorted=values.slice().sort((a,b)=>a-b)
    return (sorted[Math.floor((sorted.length-1)/2)]+sorted[Math.floor(sorted.length/2)])/2
  }
  const summary={}
  for(const key of ['empty','cached','offline']){
    const rows=results.filter(row=>row.phase===key)
    const focus=rows.map(r=>r.focus).filter(Number.isFinite)
    const probe=rows.every(r=>Number.isFinite(r.prepare))?{
      prepare:median(rows.map(r=>r.prepare)),focusSamples:focus.length,
      focus:focus.length?median(focus):null,confirm:median(rows.map(r=>r.confirm)),
    }:{}
    const swipe=weapons?{
      duration:median(rows.map(r=>r.duration)),longest:median(rows.map(r=>r.longest)),frames:median(rows.map(r=>r.frames)),
    }:{}
    summary[key]={...probe,...swipe,samples:rows.length,records:records.length,
      list:median(rows.map(r=>r.list)),sheet:median(rows.map(r=>r.sheet)),menu:median(rows.map(r=>r.menu)),
      total:median(rows.map(r=>r.list+r.sheet+r.menu))}
  }
  write('summary.json',summary)
}finally{
  await shell('am','force-stop',pkg)
  server.closeAllConnections()
  server.close()
}
