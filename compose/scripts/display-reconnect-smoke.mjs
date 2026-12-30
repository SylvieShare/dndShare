import assert from 'node:assert/strict'
import path from 'node:path'

export async function displayReconnectSmoke(browser,url,output){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  for(const [route,api] of [['screen/SHOW','SHOW/presentation'],['map-screen/DEMO','DEMO/map']]){
    const context=await browser.newContext({locale:'ru-RU',viewport:{width:915,height:540}})
    try{
      const page=await context.newPage()
      const errors=[]
      let unavailable=true,auth=0,reads=0
      const publicPaths=new Set()
      page.on('pageerror',err=>errors.push(err.message))
      page.on('request',req=>{
        const path=new URL(req.url()).pathname
        if(path.startsWith('/api/sessions/')||path.startsWith('/api/char/'))errors.push('Private request: '+req.url())
        if(path.startsWith('/api/public/sessions/'))publicPaths.add(path)
      })
      await page.route(url+'api/user/checkAuth',route=>{auth++;return route.abort('failed')})
      const address=url+'api/public/sessions/'+api
      await page.route(address,route=>{
        reads++
        return unavailable?route.abort('failed'):route.continue()
      })
      const failed=page.waitForEvent('requestfailed',{predicate:req=>req.url()===address,timeout:14000})
      await page.goto(url+'#/'+route)
      await failed
      await page.waitForTimeout(1700)
      const name=browser.browserType().name()+'-'+route.split('/')[0]
      const offline=await page.screenshot({path:path.join(output,name+'-offline-start.png')})
      const attempts=reads
      const recovered=page.waitForResponse(r=>r.url()===address&&r.ok(),{timeout:12000})
      unavailable=false
      await recovered
      assert.ok(reads>attempts)
      assert.ok(auth>0)
      await page.waitForTimeout(1900)
      const connected=await page.screenshot({path:path.join(output,name+'-reconnected.png')})
      assert.ok(!offline.equals(connected))
      const code=api.split('/')[0]
      const channel=code==='SHOW'?'presentation/events':'map-events'
      assert.ok(publicPaths.has('/api/public/sessions/'+code+'/'+channel),JSON.stringify([...publicPaths]))
      if(code==='SHOW')assert.ok(publicPaths.has('/api/public/sessions/SHOW/encounter'))
      assert.deepEqual(errors,[])
      console.log(route,'resumed without a successful account check or user input')
    }finally{await context.close()}
  }
}
