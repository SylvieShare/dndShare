import assert from 'node:assert/strict'
import {checkScreenRecovery} from './music-recovery-smoke.mjs'

// This fixture uses real browser audio elements and a silent PCM buffer, with no external media requests.
async function syntheticTrack(page) {
  const hz=16000, bytes=hz*45*2
  const buffer=Buffer.alloc(bytes+44)
  buffer.write('RIFF',0); buffer.writeUInt32LE(bytes+36,4)
  buffer.write('WAVEfmt ',8); buffer.writeUInt32LE(16,16); buffer.writeUInt16LE(1,20)
  buffer.writeUInt16LE(1,22); buffer.writeUInt32LE(hz,24); buffer.writeUInt32LE(hz*2,28)
  buffer.writeUInt16LE(2,32); buffer.writeUInt16LE(16,34)
  buffer.write('data',36); buffer.writeUInt32LE(bytes,40)
  const handler = async route=>{
    const start=Number(route.request().headers().range?.match(/bytes=(\d+)-/)?.[1]||0)
    await route.fulfill({status:206,contentType:'audio/wav',headers:{
      'accept-ranges':'bytes','content-range':'bytes '+start+'-'+(buffer.length-1)+'/'+buffer.length,
      'cache-control':'no-store','access-control-allow-origin':'*'},body:buffer.subarray(start)})
  }
  await page.route('https://audio.fixture.test/**',handler)
  await page.addInitScript(()=>{
    window.channels=[]
    const AudioElement=window.Audio
    window.Audio=function(...args) {
      const audio=new AudioElement(...args)
      window.channels.push(audio)
      return audio
    }
  })
  return buffer
}

export async function musicSmoke(page,url,capture,requests,recovery=false) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const buffer=await syntheticTrack(page)
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(410)}
  const expectResponse=(path,method)=>page.waitForResponse(r=>r.request().method()===method && r.url()===url+'api/'+path,{timeout:8500})
  await page.goto(url+'#/music')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('music-library',1450)
  const choose=page.waitForEvent('filechooser',{timeout:5000})
  await tap(354,146)
  const uploaded=expectResponse('music/tracks','POST')
  await (await choose).setFiles({name:'test.wav',mimeType:'audio/wav',buffer})
  assert.ok((await uploaded).ok())
  await page.waitForTimeout(700)
  await tap(167,89)
  await tap(94,216)
  await tap(342,297)
  await capture('music-system-track')
  const link=expectResponse('music/albums/4/tracks','POST')
  await tap(326,502)
  const result=await link
  assert.ok(result.ok())
  assert.equal(result.request().postDataJSON().trackId,11)
  assert.ok(!requests.some(r=>r==='PATCH /music/tracks/11'||r==='DELETE /music/tracks/11'))

  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  await tap(155,91)
  await tap(147,307)
  await page.waitForTimeout(800)
  const order=expectResponse('music/albums/4/order','PUT')
  await page.mouse.move(160,299)
  await page.mouse.down()
  await page.waitForTimeout(730)
  await page.mouse.move(171,360,{steps:14})
  await page.waitForTimeout(160)
  await page.mouse.up()
  assert.deepEqual((await order).request().postDataJSON().trackIds,[12,11])
  await capture('music-order')
  await tap(355,201)
  await tap(103,252)
  await tap(83,322)
  await tap(108,389)
  await capture('music-range')
  assert.equal(requests.filter(r=>r==='PUT /music/albums/4/order').length,1)
  await page.goto(url+'#/sessions/table?view=music')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1600)
  const started=expectResponse('sessions/table/music','PUT')
  await tap(81,327)
  const state=(await started).request().postDataJSON()
  assert.equal(state.playing,true)
  assert.equal(state.trackId,12)
  await capture('music-active')
  await page.waitForFunction(()=>window.channels.at(-1)?.currentTime>0.15 && !window.channels.at(-1)?.paused,null,{timeout:5000})
  const endpoint=url+'api/sessions/table/music'
  if(recovery) await page.route(endpoint,route=>route.fulfill({status:503,json:{}}),{times:1})
  const pause=expectResponse('sessions/table/music','PUT')
  await tap(120,347)
  const paused=(await pause).request().postDataJSON()
  assert.equal(paused.playing,false)
  assert.ok(paused.positionSec>0)
  assert.ok(await page.evaluate(()=>window.channels.at(-1).paused))
  if(recovery) {
    assert.equal((await pause).status(),503)
    const retry=expectResponse('sessions/table/music','PUT')
    await capture('music-paused-offline',120)
    assert.equal((await retry).status(),204)
    assert.deepEqual((await retry).request().postDataJSON(),paused)
    assert.equal((await (await page.request.get(endpoint)).json()).playing,false)
  }
  const resume=expectResponse('sessions/table/music','PUT')
  await tap(120,347)
  assert.equal((await resume).request().postDataJSON().playing,true)
  await page.goto(url+'#/sessions/table?view=story')
  await page.waitForTimeout(720)
  assert.ok(await page.evaluate(()=>!window.channels.at(-1).paused))
  await capture('music-mini')
  const interrupted=expectResponse('sessions/table/music','PUT')
  await page.evaluate(()=>window.channels.at(-1).pause())
  assert.equal((await interrupted).request().postDataJSON().playing,false)
  const playing=expectResponse('sessions/table/music','PUT')
  await tap(246,192)
  assert.equal((await playing).request().postDataJSON().playing,true)
  const original=await page.evaluate(async()=>{
    const path='/api/sessions/table/presentation'
    const original=await (await fetch(path)).json()
    await fetch(path,{method:'PUT',body:JSON.stringify({...original,broadcastMusic:true})})
    return original
  })
  await page.waitForFunction(()=>window.channels.at(-1)?.volume===0,null,{timeout:7000})
  const before=requests.length
  await page.goto(url+'#/screen/DEMO')
  await capture('music-broadcast')
  await tap(70,26)
  await page.waitForFunction(()=>window.channels.length>1 && window.channels.at(-1).currentTime>1 &&
     !window.channels.at(-1).paused && window.channels.at(-1).volume>0,null,{timeout:7000})
  if(recovery) await checkScreenRecovery(page,url,capture,endpoint,state)
  const display=requests.slice(before)
  assert.ok(display.includes('GET /public/sessions/DEMO/presentation/music'))
  assert.ok(!display.some(r=>r.startsWith('GET /music/')||r.startsWith('GET /sessions/table/music')))
  await tap(70,26)
  assert.ok(await page.evaluate(()=>window.channels.every(a=>a.paused)))
  await page.evaluate(async state=>{await fetch('/api/sessions/table/presentation',{method:'PUT',body:JSON.stringify(state)})},original)
}
