import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {gunzipSync} from 'node:zlib'
import {waitForCanvasLabel} from './canvas-actions.mjs'
import {wizardDraft} from './wizard-choices-smoke.mjs'
import {captureWizardStage} from './wizard-picks-review.mjs'

export function originFixtures(){
  const {editions,suggests}=JSON.parse(gunzipSync(readFileSync(new URL('../parity/wizard-v1.json.gz',import.meta.url))))
  return editions.map(({items,id,version})=>{
    const race=items.find(i=>i.typeId===8 && i.name===(version==='2014'?'Дварф':'Аасимар'))
    const subrace=version==='2014'?items.find(i=>i.id===race.data.subraces[0].id):null
    const charClass=items.find(i=>i.typeId===9 && i.name==='Жрец')
    const subclass=charClass.data.subclass_level===1?items.find(i=>i.id===charClass.data.subclasses[0].id):null
    const variant=race.data.variants?.[0]?.value??''
    assert.ok(race&&charClass&&(subrace||variant))
    assert.ok(items.every(i=>!i.userId))
    function configure(data){
      data.items=items
      data.sources[0].versions.find(v=>v.version===version).id=id
      Object.assign(data.context,{sourceVersionId:id,version})
      data.user.gameContext=data.context
      data.reviewSuggests=suggests
      data.contentSources=[...new Map(items.flatMap(i=>i.contentSources??[]).map(b=>[b.id,b])).values()]
      for(const type of [1,2,4,10,12,13,14,16,17,18,19])
        data.types.push({id:type,name:'Раздел '+type,fields:[],countItems:items.filter(i=>i.typeId===type).length})
    }
    return {version,id,items,race,subrace,charClass,subclass,variant,configure}
  })
}

export async function reviewOrigins(page,origin,client,save,fixture,sizes){
  const {version,id,items,race,subrace,charClass,subclass,variant}=fixture
  const cdp=await page.context().newCDPSession(page)
  const path=origin+(client?'/#/':'/')+'chars/new'
  await page.route(origin+'/api/items?*',route=>{
    const q=new URL(route.request().url()).searchParams
    const type=Number(q.get('typeId')), offset=Number(q.get('offset'))||0, limit=Number(q.get('limit'))||40
    return route.fulfill({json:{items:items.filter(i=>i.typeId===type).slice(offset,offset+limit)}})
  })
  await page.goto(path)
  if(client)await page.waitForSelector('canvas')
  await page.waitForTimeout(2400)
  for(const [step,key,label] of [[1,'origin','Происхождение'],[2,'class','Класс']]){
    const picked={race,subrace,...(step===2?{charClass,subclass}:{})}
    const selected=Object.fromEntries(Object.entries(picked).filter(([,v])=>v).map(([k,v])=>[k,v.id]))
    const draft={version,step,name:'Мира',raceVariant:variant}
    if(client)await wizardDraft(page,{...draft,editionId:id,selected})
    else await page.evaluate(d=>localStorage.setItem('dnd-create-wizard-v2',JSON.stringify(d)),{...draft,flowVersion:4,...picked})
    const start=performance.now()
    await page.reload()
    if(client){
      await page.waitForSelector('canvas')
      // The title below the selected art, outside the navigation and the progress bar.
      await waitForCanvasLabel(page,{x:27,y:389,width:198,height:31},55)
    }else{
      await page.getByText(step===1?race.name:charClass.name,{exact:true}).filter({visible:true}).first().waitFor({timeout:8000})
    }
    const readyMs=Math.round(performance.now()-start)
    await page.waitForTimeout(1200)
    const heap=await cdp.send('Runtime.getHeapUsage')
    console.log(JSON.stringify({profile:key,version,client:client?'compose':'vue',rows:items.length,readyMs,
      jsHeapMiB:Math.round(heap.usedSize/1048576),backingStoreMiB:Math.round(heap.backingStorageSize/1048576)}))
    if(client){
      const restored=await wizardDraft(page,null,id)
      assert.deepEqual(restored.selected,selected)
      assert.equal(restored.step,step)
    }
    await captureWizardStage(page,save,sizes,'profile-'+key+'-'+version,label+' · '+version)
  }
  await cdp.detach()
}
