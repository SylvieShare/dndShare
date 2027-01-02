import {returnBeforeFrame} from './foreground-return.mjs'
import assert from 'node:assert/strict'
import {join} from 'node:path'

// The audience must not keep seeing a letter while a different scene loads.
export async function displayPrivacy(browser,url,output){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/public/sessions/SHOW/'
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:915,height:540},serviceWorkers:'block'})
  const page=await context.newPage()
  const errors=[]
  page.on('pageerror',error=>errors.push(error.message))
  page.on('request',req=>{
    if(new URL(req.url()).pathname.startsWith('/api/sessions/'))errors.push('Private request '+req.url())
  })
  let mode='material',visible=true,revision=1
  let policyStatus=200,holdPolicy=false
  let renewalGate=null
  const combat=Promise.withResolvers(),retry=Promise.withResolvers()
  const name=browser.browserType().name()
  const sample=async(label,expected)=>{
    await page.waitForTimeout(500)
    const shot=await page.screenshot({path:join(output,name+'-privacy-'+label+'.png')})
    const {paper,lit}=await page.evaluate(async data=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,image.width,image.height).data
      let bright=0,lit=0
      for(let i=0;i<pixels.length;i+=4){
        if(pixels[i]>214&&pixels[i+1]>210&&pixels[i+2]>185)bright++
        if(Math.max(pixels[i],pixels[i+1],pixels[i+2])>12)lit++
      }
      return {paper:bright/(pixels.length/4),lit}
    },shot.toString('base64'))
    console.log(name,label,paper.toFixed(3),lit)
    if(label==='blackout'||label==='late-combat')assert.equal(lit,0,'Blackout must cover the entire screen')
    assert.ok(expected?paper>.75:paper<.08,label+' letter coverage '+paper)
  }
  const policy=()=>page.waitForResponse(r=>r.url()===root+'presentation',{timeout:9000})
  try{
    await page.route(root+'presentation',async route=>{
      if(renewalGate)await renewalGate.promise
      if(holdPolicy)await retry.promise
      if(policyStatus===0)return route.abort('failed')
      const json={mode,visible,revision,timers:[],transition:'cut',displayScale:100}
      if(mode==='material'&&visible)json.material={id:1,kind:'note',noteStyle:'letter',content:'Письмо для игроков',name:'Письмо'}
      return route.fulfill({status:policyStatus,json:policyStatus===200?json:{}})
    })
    await page.route(root+'encounter',async route=>{
      await combat.promise
      return route.fulfill({json:{active:true,round:1,combatants:[],graveyard:[]}})
    })
    const ready=policy()
    await page.goto(url+'#/screen/SHOW')
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1000)
    await sample('letter',true)
    for (const [label,wake] of [
      ['foreground',()=>returnBeforeFrame(page)],
      ['online',()=>page.evaluate(()=>window.dispatchEvent(new Event('online')))],
    ]) {
      renewalGate=Promise.withResolvers()
      const renewal=page.waitForRequest(root+'presentation',{timeout:6000})
      await wake()
      await renewal
      await sample(label+'-pending',false)
      const renewed=policy()
      renewalGate.resolve()
      renewalGate=null
      await renewed
      await sample(label+'-renewed',true)
    }
    mode='combat'
    revision++
    await page.waitForRequest(root+'encounter',{timeout:9000})
    await sample('loading-combat',false)
    visible=false
    revision++
    await policy()
    await sample('blackout',false)
    combat.resolve()
    await sample('late-combat',false)
    mode='material'
    visible=true
    revision++
    await policy()
    await sample('revealed',true)
    policyStatus=0
    await page.waitForEvent('requestfailed',{predicate:r=>r.url()===root+'presentation',timeout:9000})
    await sample('lost',false)
    holdPolicy=true
    policyStatus=404
    await page.waitForRequest(root+'presentation',{timeout:9000})
    await sample('retry',false)
    const declined=policy()
    retry.resolve()
    assert.equal((await declined).status(),404)
    await sample('revoked',false)
    policyStatus=200
    holdPolicy=false
    revision++
    await policy()
    await sample('restored',true)
    assert.deepEqual(errors,[])
  }finally{
    renewalGate?.resolve()
    combat.resolve()
    retry.resolve()
    await context.close()
  }
}
