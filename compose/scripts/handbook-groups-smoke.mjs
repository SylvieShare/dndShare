import assert from 'node:assert/strict'

// Mirrors mappings supplied by handbook schemas. The first field has no filter options.
export function groupFixture({types,items}){
  const type=types.find(t=>t.id===5)
  type.fields=[
    {key:'combat',type:'object',name:'Параметры',fields:[{key:'cr',name:'Опасность',type:'string',group:true}]},
    {key:'lvl',name:'Круг',type:'int',filter:true,group:true,filter_values:[0,1,2],filter_labels:{0:'Заговор'}},
  ]
  const seed=items.find(r=>r.id===53)
  seed.data.combat={cr:'10'}
  seed.data.lvl=1
  for(const [index,cr] of ['2','1/2','1/8','1/4','1/4'].entries()){
    items.push({...seed,id:13550+index,name:'Сияние '+(index+1),data:{...seed.data,combat:{cr}}})
  }
}

export async function handbookGroupsSmoke(page,url,capture,requests,offline){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const tag=offline?'local':'online'
  await page.setViewportSize({width:390,height:915})
  if(offline){
    await page.waitForURL(url+'#/chars')
    await page.waitForTimeout(1700)
    assert.ok(requests.includes('GET /handbook/sync'))
    await page.route(url+'api/**',route=>route.abort('internetdisconnected'))
  }
  const start=requests.length
  const route=url+'#/handbook/objects/5?sourceVersionId=1&group=combat.cr'
  await page.goto(route)
  await capture('groups-'+tag,1600)
  assert.equal(page.url(),route)
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(500)}
  async function press(name) {
    const options={name,exact:typeof name==='string'}
    const target=page.getByRole('button',options).or(page.getByRole('checkbox',options))
    await target.click({timeout:8000,force:true})
    await page.waitForTimeout(500)
  }
  await tap(120,202)
  await capture('groups-'+tag+'-open')
  await tap(117,260)
  await capture('groups-'+tag+'-card')
  const first=page.url()
  assert.match(first,/item=13552\b/)
  assert.match(first,/group=combat\.cr/)
  await tap(80,34)
  await capture('groups-'+tag+'-return')
  await tap(117,260)
  assert.equal(page.url(),first,'Returning to a group lost its expanded state')
  await tap(80,34)
  await tap(115,206)
  await tap(120,260)
  await capture('groups-'+tag+'-second')
  await tap(117,314)
  assert.match(page.url(),/item=13553\b/)
  await tap(80,34)
  await press('Фильтры')
  await capture('groups-'+tag+'-settings')
  await press(/Группировать/)
  await capture('groups-'+tag+'-choice')
  const params=()=>new URLSearchParams(new URL(page.url()).hash.split('?')[1])
  await press('Круг')
  await press('Применить')
  assert.equal(params().get('group'),'lvl')
  await capture('groups-'+tag+'-changed')
  await press(/Группа · Круг/)
  assert.equal(params().get('group'),null)
  assert.equal(params().get('sourceVersionId'),'1')
  for(const [width,height] of [[834,1100],[1440,980]]){
    await page.setViewportSize({width,height})
    await page.goto(first)
    await capture('groups-'+tag+'-split-'+width,1250)
    assert.equal(params().get('item'),'13552')
    await page.goto(route)
    await capture('groups-'+tag+'-list-'+width,650)
  }
  if(offline)assert.ok(!requests.slice(start).some(r=>r.startsWith('GET /items')))
  else assert.ok(requests.slice(start).some(r=>r==='GET /items'))
  console.log('Grouping, changing field, split view and return passed',tag)
}
