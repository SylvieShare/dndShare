import assert from 'node:assert/strict'
import {join} from 'node:path'

export async function sheetLinksSmoke(root,url,requests,output) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const browser=root.context().browser()
  const errors=[]
  const start=requests.length
  const screen=async(page,name,delay=900)=>{
    await page.waitForTimeout(delay)
    await page.screenshot({path:join(output,'link-'+name+'.png')})
  }
  async function visit(route,{guest=false,width=390}={}) {
    const page=await browser.newPage({locale:'ru-RU',viewport:{width,height:915}})
    page.setDefaultTimeout(9500)
    page.on('pageerror',err=>errors.push(err.message))
    if(guest)await page.route(url+'api/user/checkAuth',r=>r.fulfill({json:{auth:false}}))
    let reads=0
    await page.route(url+'api/char/blocked',r=>{
      reads++
      return r.fulfill({status:guest?401:403,json:{}})
    })
    await page.route(url+'api/char/missing',r=>r.fulfill({status:404,json:{}}))
    await page.route(url+'api/sessions/lost',r=>r.fulfill({status:404,json:{}}))
    await page.route(url+'api/sessions/lost/live',r=>r.fulfill({status:204}))
    const denied=route==='/char/blocked'||route==='/char/missing'||route==='/sessions/lost'
      ? page.waitForResponse(r=>r.url()===url+'api'+route&&r.status()>=400,{timeout:16000}) : null
    await page.goto(url+'#'+route)
    await page.waitForSelector('canvas')
    if(denied)await denied
    await page.waitForTimeout(1400)
    return {page,reads:()=>reads}
  }

  for(const [route,name,options] of [
    ['/char/blocked','denied',{}],
    ['/char/blocked','guest',{guest:true}],
    ['/char/missing','missing',{}],
    ['/char/blocked?session=table','session',{}],
  ]){
    const {page,reads}=await visit(route,options)
    try {
      await screen(page,name,400)
      const length=await page.evaluate(()=>window.history.length)
      if(name==='denied'){
        assert.equal(reads(),1)
        const repeated=page.waitForResponse(r=>r.url()===url+'api/char/blocked' && r.status()===403)
        await page.mouse.click(164,160)
        await repeated
        await page.waitForTimeout(460)
        assert.equal(reads(),2)
      }
      if(name==='guest'){
        await page.mouse.click(307,161)
        await screen(page,'login',530)
        await page.keyboard.press('Escape')
        await page.waitForTimeout(500)
      }
      const target=name==='guest'?'/handbook':name==='session'?'/sessions/table':'/chars'
      await page.mouse.click(name==='guest'?212:297,161)
      await page.waitForURL(url+'#'+target)
      assert.equal(await page.evaluate(()=>window.history.length),length)
      await screen(page,name+'-exit',710)
    }finally{await page.close()}
  }

  const lost=await visit('/sessions/lost')
  try {
    await screen(lost.page,'lost-session')
    await lost.page.mouse.click(292,161)
    await lost.page.waitForURL(url+'#/sessions')
  }finally{await lost.page.close()}

  const {page}=await visit('/char/hero?tab=weapons&session=table')
  try {
    await screen(page,'weapon')
    const before=requests.filter(r=>r==='GET /char/hero').length
    const history=await page.evaluate(()=>window.history.length)
    await page.mouse.click(154,178)
    await screen(page,'spells')
    assert.equal(new URL(page.url()).hash,'#/char/hero?tab=spells&session=table')
    assert.equal(await page.evaluate(()=>window.history.length),history)
    assert.equal(requests.filter(r=>r==='GET /char/hero').length,before)
    await page.reload()
    await page.waitForSelector('canvas')
    await screen(page,'spells-reloaded',1900)
    await page.mouse.click(30,40)
    await page.waitForURL(url+'#/sessions/table')
    await screen(page,'session-return')
  }finally{await page.close()}

  for(const [id,tabs] of [['runner',['skills','combat','cyberware','netrunning','roles']],['night',['stats','abilities','advantages','personality','journal']]]){
    const {page}=await visit('/char/'+id+'?tab='+tabs[0])
    try{
      const loads=()=>requests.filter(r=>r==='GET /char/'+id).length
      const first=loads()
      const frames=new Set()
      assert.ok(first>0)
      for(const tab of tabs){
        await page.goto(url+'#/char/'+id+'?tab='+tab)
        await screen(page,id+'-'+tab)
        frames.add((await page.screenshot({clip:{x:5,y:140,width:380,height:440}})).toString('base64'))
        assert.equal(loads(),first)
      }
      assert.equal(frames.size,tabs.length,'Different links resolved to the same visible section')
      const history=await page.evaluate(()=>window.history.length)
      await page.mouse.click(id==='runner'?111:87,98)
      await page.waitForURL(url+'#/char/'+id+'?tab='+(id==='runner'?'skills':'stats'))
      assert.equal(await page.evaluate(()=>window.history.length),history)
      assert.equal(loads(),first)
    }finally{await page.close()}
  }
  assert.deepEqual(errors,[])
  assert.deepEqual(requests.slice(start).filter(r=>r.startsWith('PATCH /char/')||r.startsWith('DELETE ')),[])
}
