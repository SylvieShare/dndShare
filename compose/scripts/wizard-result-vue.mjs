import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import {fileURLToPath} from 'node:url'

// Replay the real frozen client against the same disposable fixture API in a clean browser profile.
export async function openWizardResultInVue(page,url,uuid,original) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=fs.realpathSync(process.env.DND_TEST_VUE_DIST)
  const info=JSON.parse(fs.readFileSync(path.join(root,'build-info.json')))
  const dir=fileURLToPath(new URL('../build/smoke/',import.meta.url))
  const context=await page.context().browser().newContext({serviceWorkers:'block',locale:'ru-RU',viewport:{width:1280,height:940}})
  const failures=[],writes=[]
  try {
    await context.route('**/*',async route=>{
      const req=route.request()
      const target=new URL(req.url())
      if(target.origin!==new URL(url).origin)return route.abort()
      if(target.pathname.startsWith('/api/')){
        if(req.method()!=='GET' && target.pathname.startsWith('/api/char/'))writes.push([req.method(),target.pathname,req.postData()])
        return route.continue()
      }
      const file=path.resolve(root,'.'+(path.extname(target.pathname)?target.pathname:'/index.html'))
      if(!file.startsWith(root+path.sep)||!fs.existsSync(file)||!fs.statSync(file).isFile())return route.fulfill({status:404})
      return route.fulfill({path:file})
    })
    const vue=await context.newPage()
    vue.on('pageerror',err=>failures.push(err.message))
    await vue.goto(url+'char/'+uuid+'?tab=spells')
    await vue.getByText('Волшебная рука',{exact:true}).nth(1).waitFor({timeout:15000})
    await vue.waitForTimeout(1700)
    await vue.screenshot({path:path.join(dir,'wizard-result-vue.png')})
    const text=await vue.locator('body').innerText()
    assert.ok(text.includes(original.data.values.name))
    assert.ok(text.includes('Атлет') && text.includes('Щит'))
    assert.equal(await vue.getByText('Волшебная рука',{exact:true}).count(),2)
    assert.deepEqual(failures,[])
    // Opening the old sheet provisions its blank journal and caches six
    // calculated modifiers. No change to a character value is allowed.
    for(const [method,route,body] of writes){
      if(route==='/api/char/'+uuid+'/journals'){
        assert.equal(method,'POST')
        assert.deepEqual(JSON.parse(body),{name:''})
        continue
      }
      assert.equal(method,'PATCH')
      assert.equal(route,'/api/char/'+uuid+'/data')
      for(const patch of JSON.parse(body).patches){
        assert.equal(patch.op,'set')
        assert.match(patch.path.join('.'),/^var(\.stats(\.[1-6])?)?$/)
      }
    }
    const reopened=await (await context.request.get(url+'api/char/'+uuid)).json()
    const stats=Object.fromEntries(['STR','DEX','CON','INT','WIS','CHA'].map((key,i)=>{
      const {base,bonuses}=original.data.values[key].value
      return [i+1,Math.floor((base+bonuses.reduce((sum,row)=>sum+row.value,0)-10)/2)]
    }))
    assert.deepEqual(reopened.data,{...original.data,var:{stats}})
    console.log('Vue',info.version,'opened both spell sources, verified modifiers and preserved all Compose values')
  } finally {await context.close()}
}
