import assert from 'node:assert/strict'

// Playback uses only the public projection. The distinctive cyan silhouette measures the visible actor.
export async function displayQueueSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/public/sessions/SHOW/'
  const start=requests.length
  const refresh=[]
  page.on('request',req=>{
    if(req.url()===root+'presentation')refresh.push('mode')
    if(req.url()===root+'encounter')refresh.push('turn')
  })
  const svg='<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 1L23 10L18 21H6L1 10Z"/></svg>'
  const state='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M4 12h16M12 4v16"/><circle cx="12" cy="12" r="10"/></svg>'
  const combatants=Array.from({length:31},(_,i)=>({
    uid:'actor-'+i,type:'npc',name:['Ледяной страж','Алый рыцарь','Элементаль','Лучник'][i%4],
    avatarSvg:svg,color:i===0?'#00fffe':'#ff5656',markerLetter:String.fromCharCode(1040+i),
    states:[{name:'Ярость',color:'#f9ed00',svg:state},{name:'Защита',color:'#66ce83',svg:state}],
    health:i===1?{kind:'down',current:0,maximum:32,label:'При смерти'}
      :{kind:'wounded',current:14,maximum:32,label:'Ранен'},surprised:i%2===1
  }))
  const graveyard=Array.from({length:13},(_,i)=>({key:String(i),name:'Тень '+(i+1),count:i+1,avatarSvg:svg}))
  let interrupted=false,visible=true
  let currentUid='actor-0',round=0,displayScale=100,showHealth=true,showGraveyard=true
  await page.route(root+'presentation',route=>route.fulfill({json:{
    visible,mode:'combat',showHealth,healthDisplay:'numbers',showGraveyard,displayScale,timers:[],serverTime:1700000000000
  }}))
  await page.route(root+'encounter',route=>interrupted?route.abort():route.fulfill({json:{active:true,currentUid,round,combatants,graveyard}}))
  const next=()=>page.waitForResponse(r=>r.url()===root+'encounter'&&r.ok(),{timeout:10000})
  const ink=async()=>{
    const shot=await page.screenshot()
    return page.evaluate(async encoded=>{
      const image=new Image()
      image.src='data:image/png;base64,'+encoded
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,image.width,image.height).data
      let hero=0,queue=0
      for(let i=0;i<pixels.length;i+=4){
        if(pixels[i]<60&&pixels[i+1]>200&&pixels[i+2]>200)hero++
        if(i<pixels.length*.38&&pixels[i]>145&&pixels[i+1]>135&&pixels[i+2]<80&&Math.abs(pixels[i]-pixels[i+1])<35)queue++
      }
      return {hero,queue}
    },shot.toString('base64'))
  }
  await page.setViewportSize({width:1440,height:980})
  const ready=next()
  await page.goto(url+'#/screen/SHOW')
  await ready
  await capture('display-queue-wide',1700)
  const before=await ink()
  assert.ok(before.hero>18000&&before.queue>20,JSON.stringify(before))
  refresh.length=0
  currentUid='actor-1'
  round=1
  showHealth=false
  showGraveyard=false
  await next()
  await capture('display-queue-turn',900)
  assert.ok((await ink()).hero<300,'The previous actor remained on screen')
  currentUid='actor-0'
  showHealth=true
  showGraveyard=true
  for(const [name,width,height,scale] of [['phone',390,915,100],['fold',710,845,125],['tv',1920,1080,125],['landscape',915,390,75]]){
    displayScale=scale
    await page.setViewportSize({width,height})
    await next()
    await capture('display-queue-'+name,850)
    const result=await ink()
    assert.ok(result.hero>2800&&result.queue>2,JSON.stringify({name,...result}))
  }
  // The encounter changes independently of the presentation revision.
  // Even identical mode responses must refresh the current turn.
  const complete=refresh.slice(0,refresh.lastIndexOf('turn')+1)
  assert.ok(complete.length>=10,JSON.stringify(complete))
  assert.deepEqual(complete,Array(Math.floor(complete.length/2)).fill(['mode','turn']).flat())
  console.log('Verified mode and combat reads',complete.length/2)
  // Register before the viewport changes. A pending refresh may fail
  // while setViewportSize is still waiting for the new layout.
  const failed=page.waitForEvent('requestfailed',{predicate:r=>r.url()===root+'encounter',timeout:8500})
  interrupted=true
  showHealth=false
  showGraveyard=false
  await page.setViewportSize({width:1440,height:980})
  await failed
  await capture('display-queue-disconnected',600)
  assert.ok((await ink()).hero>18000,'A transient refresh discarded the last public turn')
  visible=false
  await page.waitForResponse(r=>r.url()===root+'presentation'&&r.ok(),{timeout:8500})
  await capture('display-queue-blackout',600)
  assert.deepEqual(await ink(),{hero:0,queue:0})
  assert.ok(!requests.slice(start).some(r=>r.includes('/sessions/table')||r.includes('error-report-review')))
}
