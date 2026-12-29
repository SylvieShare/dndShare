import assert from 'node:assert/strict'
import {mkdirSync} from 'node:fs'
import {join} from 'node:path'
import {chromium} from 'playwright'

export async function sessionFixture(origin,hero,label){
  assert.match(origin,/^http:\/\/127\.0\.0\.1:\d+$/)
  assert.match(hero,/^[0-9a-f-]{36}$/)
  const output=join(process.env.DND_COMPOSE_OUTPUT,label)
  mkdirSync(output,{recursive:true})
  const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM||undefined,
    args:['--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1']})
  const errors=[],requests=[]
  const actor=origin+'/api/char/'+hero
  const sessions=origin+'/api/sessions'
  async function login(name){
    const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers:'block'})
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
  return {browser,requests,errors,actor,sessions,login,shot,tap}
}
