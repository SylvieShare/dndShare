import assert from 'node:assert/strict'
import fs from 'node:fs'
import {projectedRedStats} from './red-fixture.mjs'
import path from 'node:path'
import {fileURLToPath} from 'node:url'

// Local test pages only. Keep API calls on the isolated origin and serve the
// static files from the exact frozen distribution, never a live site.
export async function serveFrozenVue(targetPage,url,root,redCatalogue,writes=[]){
    assert.equal(new URL(url).hostname,'127.0.0.1')
    await targetPage.route('**/*',async route=>{
      const req=route.request()
      const target=new URL(req.url())
      if(target.origin!==new URL(url).origin)return route.abort()
      if(redCatalogue && target.pathname==='/api/cyberpunk-red/catalogue')
        return route.fulfill({json:{items:redCatalogue}})
      if(target.pathname.startsWith('/api/')){
        if(req.method()!=='GET' && target.pathname.startsWith('/api/char/'))writes.push([req.method(),target.pathname,req.postData()])
        return route.continue()
      }
      const file=path.resolve(root,'.'+(path.extname(target.pathname)?target.pathname:'/index.html'))
      if(!file.startsWith(root+path.sep)||!fs.existsSync(file)||!fs.statSync(file).isFile())return route.fulfill({status:404})
      return route.fulfill({path:file})
    })
}

// Replay the real frozen client against the same disposable fixture API in a clean browser profile.
export async function openWizardResultInVue(page,url,uuid,original,{kind='grant',redCatalogue,roleTitle='Рокер',caseId=kind}={}) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=fs.realpathSync(process.env.DND_TEST_VUE_DIST)
  const info=JSON.parse(fs.readFileSync(path.join(root,'build-info.json')))
  const dir=fileURLToPath(new URL('../build/smoke/',import.meta.url))
  const context=await page.context().browser().newContext({serviceWorkers:'block',locale:'ru-RU',viewport:{width:1280,height:940}})
  const failures=[],writes=[]
  try {
    await serveFrozenVue(context,url,root,redCatalogue,writes)
    const vue=await context.newPage()
    vue.on('pageerror',err=>failures.push(err.message))
    const red=kind==='red'
    const values=original.data.values
    const expectedStats=red?projectedRedStats(values,redCatalogue):null
    const name=red?values.identity.handle:values.name
    const route=url+'char/'+uuid+(red?'':kind==='grant'?'?tab=spells':'?tab=weapons')
    const screenshot=kind==='grant'?'wizard-result-vue':'wizard-result-vue-'+caseId
    async function checkView(){
      const marker=red?roleTitle+' · 4':kind==='grant'?'Волшебная рука':'Учебный клинок'
      await vue.getByText(marker,{exact:true}).nth(kind==='grant'?1:0).waitFor({timeout:15000})
      await vue.waitForTimeout(1700)
      const text=await vue.locator('body').innerText()
      assert.ok(text.includes(name))
      if(red){
        for(const [key,score] of Object.entries(expectedStats)){
          assert.ok(text.includes(key.toUpperCase()+'\n'+score+'\n'),key+' modifier changed')
        }
        assert.ok(text.includes('Киберимпланты') && text.includes('Роли и развитие'))
      }else if(kind==='grant'){
        assert.ok(text.includes('Атлет') && text.includes('Щит'))
        assert.equal(await vue.getByText(marker,{exact:true}).count(),2)
      }else{
        if(process.argv.includes('--wizard-rollup')){
          const hp=values.hp.current
          const summary=await vue.locator('.dnd-heading .portrait').first().getAttribute('aria-description')
          assert.ok(summary?.includes('здоровье '+hp+' из '+hp),'Unexpected HP in Vue: '+summary)
        }
        assert.ok(text.includes('Атака') && text.includes('Урон'))
        assert.equal(await vue.getByText(marker,{exact:true}).count(),1)
      }
    }
    vue.on('response',response=>{
      if(!response.ok() && response.url()===url+'api/char/'+uuid+'/data')failures.push(response.status())
    })
    await vue.goto(route)
    await checkView()
    await vue.screenshot({path:path.join(dir,screenshot+'.png')})
    const first=await (await context.request.get(url+'api/char/'+uuid)).json()
    const beforeReload=writes.length
    await vue.reload()
    await checkView()
    assert.equal(writes.slice(beforeReload).filter(([method])=>method==='PATCH').length,0)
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
    assert.equal(reopened.sourceVersionId,original.sourceVersionId)
    assert.equal(reopened.templateName,original.templateName)
    assert.deepEqual(reopened.data,first.data)
    if(red){
      assert.deepEqual(reopened.data,original.data)
    }else{
      const stats=Object.fromEntries(['STR','DEX','CON','INT','WIS','CHA'].map((key,i)=>{
        const {base,bonuses}=original.data.values[key].value
        return [i+1,Math.floor((base+bonuses.reduce((sum,row)=>sum+row.value,0)-10)/2)]
      }))
      assert.deepEqual(reopened.data,{...original.data,var:{stats}})
    }
    if(process.argv.includes('--wizard-return')){
      const {roundTrip}=await import('./wizard-return.mjs')
      await roundTrip({page,vue,url,uuid,kind,dir,reopened,caseId})
      assert.deepEqual(failures,[])
    }
    console.log('Vue',info.version,caseId,'opened twice and preserved all Compose values')
  } finally {await context.close()}
}
