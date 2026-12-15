import assert from 'node:assert/strict'

// Fresh profile per size, without a prior list in IndexedDB. Hold the same
// request for a loading snapshot and release it with an intentional 503.
// A second response must reach the client before we capture the empty state.
export async function characterStates({browser,origin,client,width,height,save}) {
  assert.equal(new URL(origin).hostname,'127.0.0.1')
  const page=await browser.newPage({locale:'ru-RU',viewport:{width,height},serviceWorkers:'block'})
  const prefix=origin+(client?'/#/':'/')
  const warnings=[]
  const writes=[]
  let requests=0,errors=0,completed=0,visited=0
  let unlocked,retry=false
  const pause=new Promise(resolve=>{unlocked=resolve})
  await page.route('**/*',async route=>{
    const url=new URL(route.request().url())
    if(url.origin!==origin)return route.abort()
    const name=url.pathname
    if(name.startsWith('/api/') && route.request().method()!=='GET')writes.push(name)
    if(name==='/api/chars'){
      requests++
      await pause
      if(!retry){
        errors++
        return route.fulfill({status:503,json:{}})
      }
      completed++
      return route.fulfill({json:{chars:[],sessionsByChar:{}}})
    }
    if(name==='/api/user/checkAuth'){
      const json=await (await route.fetch()).json()
      json.user.roles=[]
      return route.fulfill({json})
    }
    if(name==='/api/char/hero'){
      visited++
      const json=await (await route.fetch()).json()
      return route.fulfill({json:{...json,userId:32,publicVisible:true}})
    }
    if(name==='/api/char/hero/journal')return route.fulfill({json:{sources:[],journal:null,canSelectSource:false,canEdit:false}})
    if(name==='/api/char/hero/sessions')return route.fulfill({json:{sessions:[]}})
    return route.continue()
  })
  page.on('pageerror',err=>warnings.push(err.message.slice(0,120)))
  page.on('response',response=>{
    const {pathname}=new URL(response.url())
    if(response.status()===503 && pathname==='/api/chars')return
    if(response.status()>=400 && !pathname.endsWith('favicon.ico'))warnings.push(response.status()+' '+pathname)
  })
  const capture=async (key,title)=>save(page,key,title,[...new Set(warnings)])
  try {
    const started=page.waitForRequest(r=>new URL(r.url()).pathname==='/api/chars',{timeout:14000})
    await page.goto(prefix+'chars',{waitUntil:'domcontentloaded'})
    await started
    if(client)await page.waitForSelector('canvas')
    else await page.getByLabel('Загружаем персонажей').waitFor({timeout:8000})
    await page.waitForTimeout(720)
    assert.ok(requests>0 && !errors && !completed)
    await capture('loading','Загрузка списка')
    unlocked()
    if(!client)await page.getByLabel('Загружаем персонажей').waitFor({state:'hidden',timeout:8000})
    await page.waitForTimeout(830)
    assert.ok(errors>0)
    await capture('problem','Ошибка списка')
    retry=true
    const response=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/chars' && r.ok(),{timeout:6500})
    if(client) {
      const [x,y]=width===390?[304,209]:width===834?[594,209]:[946,209]
      await page.mouse.click(x,y,{delay:75})
    } else {
      const button=page.getByRole('button',{name:'Повторить',exact:true}).first()
      if(await button.isVisible())await button.click()
      else {
        // The current Vue router turns a rejected prefetch into null.
        console.log('Vue list has no retry action at',width,'after 503. Reloading.')
        await page.reload()
      }
    }
    await response
    await page.waitForTimeout(730)
    if(client)assert.equal(completed,1)
    else assert.ok(completed>=1) // Vue may also retry through background sync.
    await capture('empty','Пустой список')
    await page.goto(prefix+'char/hero')
    await page.waitForTimeout(1660)
    assert.ok(visited>0)
    await capture('visitor','Публичный лист')
    assert.deepEqual(writes,[])
  } finally {unlocked();await page.close()}
}
