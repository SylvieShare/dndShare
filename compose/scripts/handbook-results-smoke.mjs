import assert from 'node:assert/strict'

// Reproduce the server's 30-result cap with isolated public records.
export async function handbookResultsSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const rows=Array.from({length:86},(_,i)=>({
    id:13000+i,typeId:5,name:'Иней '+String(i+1).padStart(2,'0'),nameEn:'Frost '+(i+1),
    data:{lvl:i%3,description:'Тестовая запись '+(i+1)},contentSources:[{id:1,name:'Книга игрока'}],
    compatibility:[{sourceVersionId:1,status:'native'}]
  }))
  const reads=[]
  await page.route(url+'api/item-types**',async route=>{
    const response=await route.fetch()
    const reply=await response.json()
    reply.types.find(t=>t.id===5).fields=[
      {key:'lvl',name:'Круг',type:'int',filter:true,group:true,filter_values:[0,1,2],filter_labels:{0:'Заговор'}},
      {key:'ritual',name:'Ритуал',type:'boolean',filter:true},
    ]
    const scope=new URL(route.request().url()).searchParams.get('sourceId')
    if(scope==='2')reply.types=reply.types.filter(t=>t.id!==5)
    if(!scope)reply.types.find(t=>t.id===5).sourceId=1
    await route.fulfill({response,json:reply})
  })
  await page.route(url+'api/items**',async route=>{
    const {pathname,searchParams:q}=new URL(route.request().url())
    const offset=Number(q.get('offset'))||0
    const limit=Number(q.get('limit'))||40
    const type=Number(q.get('typeId'))
    const filters=JSON.parse(q.get('filters')||'{}')
    const items=rows.filter(row=>(!type||row.typeId===type) && (!filters.lvl || filters.lvl.includes(row.data.lvl)))
    reads.push({pathname,offset,limit,type})
    if(pathname==='/api/items/search-multi')return route.fulfill({json:{items:rows.slice(0,30)}})
    if(pathname==='/api/items/by-ids')return route.fulfill({json:{items:rows.filter(r=>q.get('ids').split(',').includes(String(r.id)))}})
    if(pathname==='/api/items'||pathname==='/api/items/search')
      return route.fulfill({json:{items:items.slice(offset,offset+limit)}})
    return route.continue()
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/search?sourceVersionId=1&q=Frost')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('handbook-results',2800)
  assert.ok(reads.some(r=>r.pathname==='/api/items/search-multi'))
  assert.ok(reads.some(r=>r.pathname==='/api/items/search' && r.type===5))
  await page.mouse.move(183,490)
  await page.mouse.wheel(0,8000)
  await capture('handbook-more',1200)
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(700)}
  const control=name=>{
    const options={name,exact:typeof name==='string'}
    return page.getByRole('button',options).or(page.getByRole('checkbox',options))
  }
  async function press(name){
    // The points come from the accessibility tree. The canvas receives the pointer.
    await control(name).click({timeout:8000,force:true})
    await page.waitForTimeout(700)
  }
  await tap(182,866)
  await page.mouse.wheel(0,8000)
  await capture('handbook-second-page',1200)
  await tap(150,520)
  const opened=page.url()
  const id=Number(opened.match(/handbook\/item\/(\d+)/)?.[1])
  assert.ok(id>13040,opened)
  await tap(77,32)
  await capture('handbook-returned',1600)
  assert.ok(page.url().includes('q=Frost'))
  await tap(150,520)
  assert.equal(page.url(),opened)
  await page.goto(url+'#/handbook/objects/5?sourceVersionId=1&q=Frost')
  await page.waitForTimeout(1600)
  await capture('handbook-collection')
  await page.mouse.move(160,470)
  await page.mouse.wheel(0,8000)
  await page.waitForTimeout(1000)
  await tap(188,868)
  await page.mouse.wheel(0,8000)
  await page.waitForTimeout(1000)
  await tap(146,516)
  await capture('handbook-detail')
  const selected=page.url()
  assert.match(selected,/item=130[4-8]\d/)
  await tap(80,33)
  await capture('handbook-back',1400)
  await tap(146,516)
  assert.equal(page.url(),selected)
  await tap(80,33)
  await page.waitForTimeout(850)
  const params=()=>new URLSearchParams(page.url().split('?')[1])
  await press('Источники')
  assert.equal(await control('Применить').isEnabled(),false)
  await press('Книга игрока')
  await press('Отмена')
  assert.equal(params().get('contentSourceIds'),null)
  await press('Источники')
  await press('Книга игрока')
  await press('Применить')
  assert.equal(params().get('contentSourceIds'),'1')
  assert.equal(params().get('filters'),null)
  await press('Фильтры')
  await capture('handbook-filters')
  await press('Заговор')
  await press('Применить')
  await capture('handbook-filtered',1200)
  assert.equal(params().get('q'),'Frost')
  assert.equal(params().get('contentSourceIds'),'1')
  assert.deepEqual(JSON.parse(params().get('filters')),{lvl:[0]})
  await page.setViewportSize({width:834,height:1100})
  await capture('handbook-tablet',1200)
  await press('Фильтры')
  await capture('handbook-tablet-menu')
  await press('Сбросить')
  await press('Применить')
  assert.equal(params().get('contentSourceIds'),'1')
  assert.equal(params().get('filters'),null)
  await press('Фильтры')
  await press('Заговор')
  await press('Применить')
  await press('Источники')
  await press('Сбросить')
  await press('Применить')
  assert.equal(params().get('contentSourceIds'),null)
  assert.deepEqual(JSON.parse(params().get('filters')),{lvl:[0]})
  await press(/Круг · Заговор/)
  assert.equal(params().get('filters'),null)
  assert.equal(params().get('q'),'Frost')
  // A shared D&D collection link can arrive with the caller's V20 edition.
  await page.setViewportSize({width:390,height:915})
  const filters=encodeURIComponent(JSON.stringify({lvl:0}))
  const incoming='handbook/objects?type=5&item=13000&q=Frost&group=lvl&filters='+filters+'&contentSourceIds=1&sourceVersionId=3'
  await page.goto(url+'#/'+incoming)
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForURL(u=>u.hash.startsWith('#/handbook/objects/5?') && u.hash.includes('sourceVersionId=1'),{timeout:10000})
  const checkList=()=>{
    assert.equal(params().get('sourceVersionId'),'1')
    assert.equal(params().get('q'),'Frost')
    assert.equal(params().get('group'),'lvl')
    assert.equal(params().get('contentSourceIds'),'1')
    assert.deepEqual(JSON.parse(params().get('filters')),{lvl:[0]})
  }
  checkList()
  assert.equal(params().get('item'),'13000')
  await capture('handbook-foreign-card',1300)
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('handbook-card-reload',1900)
  assert.equal(params().get('item'),'13000')
  await tap(80,33)
  await capture('handbook-foreign-return',1200)
  assert.equal(params().get('item'),null)
  checkList()
  assert.ok(requests.every(r=>r.startsWith('GET ')))
}
