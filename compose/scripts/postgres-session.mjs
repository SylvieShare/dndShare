import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {chromium,firefox,webkit} from 'playwright'

export async function json(response,status=200){
  assert.equal(response.status(),status,response.ok()?undefined:await response.text())
  return response.json()
}

export async function databaseBrowser(origin,label){
  assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
  const engines={chromium,firefox,webkit}
  const name=process.env.DND_TEST_ENGINE||'chromium'
  assert.ok(Object.hasOwn(engines,name),'Expected chromium, firefox or webkit')
  const browser=await engines[name].launch(name==='chromium'?{
    executablePath:process.env.DND_TEST_CHROMIUM||undefined,
    args:['--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1'],
  }:{})
  console.log(label,name,browser.version())
  async function newContext(serviceWorkers='block'){
    const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers})
    // Routing disables the HTTP cache and intercepts offline reloads before
    // service workers in Firefox. Keep the offline profile free of request hooks.
    if(name!=='chromium' && serviceWorkers==='block'){
      await context.route('**/*',route=>new URL(route.request().url()).origin===origin
        ?route.continue():route.abort('blockedbyclient'))
      await context.routeWebSocket('**/*',route=>{
        if(new URL(route.url()).origin===origin.replace('http:','ws:'))route.connectToServer()
        else route.close()
      })
    }
    return context
  }
  return {browser,newContext}
}

export async function sessionFixture(origin,hero,label){
  assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
  assert.match(hero,/^[0-9a-f-]{36}$/)
  const output=join(process.env.DND_COMPOSE_OUTPUT,label)
  mkdirSync(output,{recursive:true})
  const {browser,newContext}=await databaseBrowser(origin,label)
  const errors=[],requests=[]
  const actor=origin+'/api/char/'+hero
  const sessions=origin+'/api/sessions'
  async function login(name){
    const context=await newContext()
    const result=await context.request.post(origin+'/api/user/auth',{data:{login:'release-'+name,password:'local-'+name+'-pass'}})
    assert.equal((await result.json()).auth,true)
    const page=await context.newPage()
    page.on('pageerror',err=>errors.push(err.message))
    page.on('response',response=>{
      const url=new URL(response.url())
      if(url.pathname.startsWith('/api/'))requests.push(name+' '+response.status()+' '+response.request().method()+' '+url.pathname)
      if(response.status()>=400)errors.push(name+' '+response.status()+' '+url.pathname)
    })
    return page
  }
  const shot=(page,name)=>page.screenshot({path:join(output,name+'.png')})
  const tap=async(page,x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(650)}
  async function players(withObserver=false,edition=1){
    const mail=id=>origin+'/api/char/'+id+'/interactions'
    const master=await login('guest')
    const {uuid}=await json(await master.request.post(sessions,{data:{name:'Маяк',systemId:edition,sourceVersionId:edition}}))
    const room=sessions+'/'+uuid
    async function join(name){
      const page=await login(name)
      const {chars}=await json(await page.request.get(origin+'/api/chars'))
      const [character]=chars
      const response=await page.request.post(room+'/join',{data:{charId:character.id,replaceExisting:false}})
      assert.equal(response.status(),204)
      return {page,id:character.uuid}
    }
    const owner=await join('owner'),peer=await join('peer'),observer=withObserver?await join('observer'):null
    assert.equal(owner.id,hero)
    const inbox=id=>mail(id)+'?sessionUuid='+uuid
    const history=(a,b)=>inbox(a)+'&peer='+b
    async function open({page,id}){
      const connected=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
      await page.goto(origin+'/char/'+id,{waitUntil:'domcontentloaded'})
      await connected
      await page.waitForTimeout(1700)
    }
    await Promise.all([open(owner),open(peer)])
    return {master,uuid,room,owner,peer,observer,inbox,history}
  }
  return {browser,newContext,requests,errors,actor,sessions,login,shot,tap,players}
}
