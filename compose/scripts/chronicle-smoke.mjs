import assert from 'node:assert/strict'

export const saveEvent={id:9902,sessionUuid:'table',sessionOwnerUserId:7,authorUserId:7,type:'spell_used',actorName:'Аделина',
    action:'Учебное заклинание',createdAt:'2026-12-15T10:01:00Z',visibility:'public',
    data:{savingThrow:{ability:2,dc:15,onSuccess:'half',results:[]}}}

export async function chronicleSmoke(page,url,capture){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const base=url+'api/sessions/table'
  const event=structuredClone(saveEvent)
  const target={kind:'character',charUuid:'hero',name:'Аделина',snapshot:{rulesVersion:'2014',
    values:{DEX:{value:{base:16}},lvl:{level:5},prof_bonus:{auto:true}}}}
  const sent=[]
  await page.route(base+'/events',async route=>{
    if(route.request().method()!=='GET')return route.continue()
    return route.fulfill({json:{events:[event]}})
  })
  await page.route(base+'/save-targets',route=>route.fulfill({json:{targets:[target]}}))
  await page.route(base+'/d20',route=>{
    const command=route.request().postDataJSON()
    sent.push(command)
    return route.fulfill({json:{rolls:[12],karmic:false}})
  })
  await page.route(base+'/events/9902/saves',route=>{
    const data=route.request().postDataJSON().results[0]
    sent.push(data)
    event.data.savingThrow.results.push({key:'char:hero',target:{...data.target,name:'Аделина'},result:data.result,success:true})
    return route.fulfill({json:{event}})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table?view=events')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('ordinary-start',2600)
  async function tap(x,y){await page.mouse.click(x,y);await page.waitForTimeout(600)}
  await tap(317,88)
  await capture('ordinary-review')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(600)
  await tap(82,398)
  await capture('ordinary-choose',1300)
  await tap(115,471)
  await tap(278,540)
  await capture('ordinary-result',1250)
  assert.equal(sent.length,2)
  assert.equal(sent[0].kind,'saving_throw')
  assert.equal(sent[1].result.total,15)
  assert.equal(sent[1].target.charUuid,'hero')
  assert.equal(sent[1].target.snapshot,undefined)
  console.log('Save OK')
}

export function filterEvents(){
  const event=(id,type,action,data={},actor='Лиора',master=false)=>({
    id,type,action,data,sessionOwnerUserId:7,actorName:actor,authorUserId:master?7:8,
    authorIsSessionOwner:master,authorName:master?'Мастер':'Игрок',createdAt:'2026-12-15T10:01:00Z',
    ...(master?{}:{actorCharUuid:'hero'})})
  const result={total:17,parts:[{kind:'dice',sides:20,rolls:[5,15],dropped:[0]},{kind:'flat',value:2,sign:'+'}]}
  const source={itemId:51,name:'Бард'}
  const wolf=(id,letter)=>event(id,'dice_roll','Инициатива',
    {npcActor:{uid:'wolf-'+id,name:'Волк',letter,color:'#ef995c'},result},'Волк',true)
  return [event(1,'chapter_started','Пролог',{},'',true),
    event(2,'chat_message','Сообщение',{senderCharUuid:'hero',recipientCharUuid:'peer',message:'В путь!'}),
    event(3,'encounter_finished','Бой завершён',{},'',true),wolf(4,'Б'),wolf(5,'А'),
    event(6,'money_transfer','Передача денег',{senderName:'Лиора',recipientName:'Мирра',amount:3,currencyName:'Кроны'}),
    event(7,'dice_roll','Вдохновение: Бард',{source,result}),event(8,'dice_roll','Выступление: Бард',{source,result})]
}

export async function chronicleFiltersSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const first=requests.length
  await page.goto(url+'#/sessions/table?view=events')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('filter-chronicle',2400)
  // Exclude the animated dice faces. Totals, the transfer, timestamps and group boundaries are static.
  const region=()=>page.screenshot({clip:{x:151,y:286,width:214,height:530}})
  const all=await region()
  async function tap(x,y){await page.mouse.click(x,y,{delay:45});await page.waitForTimeout(600)}
  await tap(310,203)
  await capture('filter-picker')
  await tap(157,309)
  await tap(197,441)
  await tap(92,489)
  await capture('filter-categories')
  await tap(236,359)
  await capture('filter-actors')
  await tap(95,505)
  await capture('filter-selected')
  await tap(311,602)
  await capture('filter-one')
  assert.ok(!all.equals(await region()),'Filter did not change the result list')
  await tap(323,205)
  await tap(219,601)
  await tap(312,600)
  await capture('filter-reset')
  assert.ok(all.equals(await region()),'Reset did not restore the full timeline')
  await tap(44,328)
  await capture('filter-source')
  assert.ok(!all.equals(await region()),'Reference did not open')
  await page.keyboard.press('Escape')
  await page.mouse.move(1,1)
  await capture('filter-return')
  assert.ok(all.equals(await region()),'Reference did not return to the same events')
  assert.equal(page.url(),url+'#/sessions/table?view=events')
  assert.deepEqual(requests.slice(first).filter(row=>!row.startsWith('GET ')),[])
}
