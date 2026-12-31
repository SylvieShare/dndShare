import assert from 'node:assert/strict'
import {join} from 'node:path'
import {waitForPrimaryAction,waitForCanvasLabel} from './canvas-actions.mjs'

export function configureWorldReference(data){
  data.party.session.sourceVersionId=1
  data.items.push({...data.items[4],id:31,typeId:8,name:'Человек',nameEn:'Human',data:{short_description:'Житель побережья'}})
  Object.assign(data.items.find(row=>row.id===142),{nameEn:'Troll',data:{
    combat:{cr:'5',hp:84,ac:15},identity:{alignment:'Хаотично-злой'},
    feats:[{name:'Регенерация',value:'В начале хода восстанавливает 10 хитов.'}],
    actions:[{name:'Когти',value:'Рукопашная атака.'}],
  }})
}

export async function worldReference(page,url,output,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const browser=page.context().browser().browserType().name()
  const race=process.argv.includes('--reference-race')
  const actor=url+'#/sessions/table?view=npcs&npc='+(race?53:54)
  const root=url+'api/sessions/table'
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:55});await page.waitForTimeout(650)}
  const reads=[]
  page.on('request',req=>{
    if(req.url().includes('/api/items/by-ids'))reads.push(req.url().split('ids=')[1])
  })
  const retry=process.argv.includes('--reference-retry')
  const shot=async label=>page.screenshot({path:join(output,browser+'-world-ref-'+(retry?'retry-':'')+label+'.png')})
  if(retry){
    await page.route(url+'api/handbook/sync*',route=>route.abort('failed'))
    await page.route(url+'api/items/by-ids?ids=142',route=>route.fulfill({json:{items:[]}}),{times:1})
  }
  const world=page.waitForResponse(r=>r.url()===root+'/world'&&r.ok(),{timeout:14000})
  await page.setViewportSize({width:390,height:915})
  await page.goto(actor)
  await world
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1900)
  assert.equal(page.url(),actor)
  await shot('initial')
  if(race){
    await tap(213,532)
    await waitForPrimaryAction(page,337,882)
    assert.equal(page.url(),actor)
    await shot('race')
    await tap(337,882)
    await waitForCanvasLabel(page,{x:176,y:475,width:138,height:52},90)
    assert.equal(page.url(),actor)
    assert.ok(!requests.some(r=>r.startsWith('PATCH /sessions/')))
    return
  }
  await page.mouse.move(225,708)
  await page.mouse.wheel(0,1700)
  await page.waitForTimeout(800)
  await shot('card')
  const count=()=>reads.filter(ids=>ids==='142').length
  const loaded=count()
  assert.ok(loaded<=1,'Repeated initial creature request')
  const snapshots=requests.filter(r=>r==='GET /sessions/table/world').length
  if(retry)assert.equal(loaded,1)
  await tap(153,695)
  await waitForPrimaryAction(page,337,882)
  await page.waitForTimeout(1000)
  assert.equal(page.url(),actor)
  await shot('open')
  console.log('Creature reads',browser,reads)
  assert.equal(count(),retry?loaded+1:loaded)
  for(const width of [834,1440,390]){
    await page.setViewportSize({width,height:915})
    await page.waitForTimeout(1000)
    await shot('open-'+width)
    assert.equal(page.url(),actor)
  }
  await waitForPrimaryAction(page,337,882)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(850)
  await shot('returned')
  await waitForCanvasLabel(page,{x:179,y:229,width:130,height:86},80)
  assert.equal(page.url(),actor)
  await tap(153,695)
  await waitForPrimaryAction(page,337,882)
  await tap(337,882)
  await waitForCanvasLabel(page,{x:179,y:229,width:130,height:86},80)
  assert.equal(count(),retry?loaded+1:loaded)
  assert.equal(requests.filter(r=>r==='GET /sessions/table/world').length,snapshots)
  assert.ok(!requests.some(r=>/^(PATCH|POST|DELETE|PUT) \/sessions\/table\/(npcs|locations|quests)/.test(r)))
}
