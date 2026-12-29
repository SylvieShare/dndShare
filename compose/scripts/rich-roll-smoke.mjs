import assert from 'node:assert/strict'

const node=(formula,label)=>'<span data-rich-node="dice" data-rich-payload="'+encodeURIComponent(JSON.stringify({formula,label}))+'" contenteditable="false">'+label+'</span>'
const expression='2к6 + 1d4 − 2'
const description='<p>Находка: '+node(expression,'Добыча')+'</p>'+
 '<blockquote><p>Повтор: '+node('2d6+1d4-2','Добыча')+'</p></blockquote>'+
 '<table><tr><td>Засада</td><td>'+node('1d8+3','Урон')+'</td></tr></table>'
const actions=[{uid:'loot',title:'Тайник',description,action_type:'free'}]

export function checkRichRoll(published,hero){
  assert.equal(published.actorCharUuid,hero)
  assert.equal(published.action,'Тайник · Добыча')
  assert.equal(published.type,'dice_roll')
  assert.equal(published.data.kind,'formula')
  assert.ok(!published.data.damageRoll && !published.data.attackRoll && !published.data.castId)
  const result=published.data.result
  assert.equal(result.expression,expression)
  assert.equal(result.parts.length,3)
  const [six,four,flat]=result.parts
  assert.equal(six.sides,6)
  assert.equal(six.rolls.length,2)
  assert.ok(six.rolls.every(n=>n>=1 && n<=6))
  assert.equal(four.sides,4)
  assert.equal(four.rolls.length,1)
  assert.ok(four.rolls[0]>=1 && four.rolls[0]<=4)
  assert.equal(flat.operator,'-')
  assert.equal(flat.value,2)
  assert.equal(result.total,six.rolls[0]+six.rolls[1]+four.rolls[0]-2)
}

export function configureRichRolls(data){
  data.veiled.data.values.actions=structuredClone(actions)
}

// Use the actual inline node and the shortcut on a character in a party.
// A lost acknowledgement must not draw a new set of dice or spend a resource.
export async function richRollSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const actor=url+'api/char/veiled'
  const events=url+'api/sessions/table/events'
  const get=async()=>await (await page.request.get(actor)).json()
  const baseline=await get()
  const first=requests.length
  const writes=()=>requests.slice(first).filter(row=>!row.startsWith('GET '))
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:60});await page.waitForTimeout(600)}
  const open=async(session="")=>{
    await page.goto('about:blank')
    const ready=page.waitForResponse(r=>r.url()===actor+'/sessions'&&r.ok(),{timeout:17000})
    await page.goto(url+'#/char/veiled?tab=abilities'+session)
    await ready
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2200)
  }
  await page.setViewportSize({width:390,height:915})
  await open()
  await capture('rich-rolls')
  await tap(55,353)
  await tap(340,345)
  await tap(130,256)
  const toast=()=>page.screenshot({clip:{x:26,y:845,width:172,height:40}})
  const empty=await toast()
  await tap(145,677)
  await capture('rich-roll-preview')
  assert.ok(!empty.equals(await toast()),'The popup is behind the preview')
  assert.deepEqual(writes(),[])
  // A stale deep link must not offer the only remaining room as an implicit destination.
  await open('&session=expired')
  await tap(313,319)
  await tap(145,402)
  await tap(128,852)
  await capture('rich-roll-expired')
  await tap(140,551)
  assert.deepEqual(writes(),[])
  await open()
  await tap(313,319)
  await capture('rich-roll-options')
  await tap(145,402)
  await capture('rich-roll-shortcut')
  await tap(128,852)
  await capture('rich-roll-details')
  assert.deepEqual(writes(),[])
  const packets=[]
  const interrupt=async route=>{
    if(route.request().method()!=='POST')return route.continue()
    const saved=await route.fetch()
    assert.ok(saved.ok())
    packets.push(route.request().postDataJSON())
    if(packets.length===1)return route.abort()
    return route.fulfill({response:saved})
  }
  await page.route(events,interrupt)
  try {
    await tap(140,551)
    await capture('rich-roll-lost')
    assert.equal(packets.length,1)
    const published=packets[0]
    checkRichRoll(published,'veiled')
    await open()
    await capture('rich-roll-retry')
    await tap(135,242)
    await capture('rich-roll-confirmed')
    assert.equal(packets.length,2)
    assert.deepEqual(packets[1],published)
    const timeline=(await (await page.request.get(events)).json()).events
    assert.equal(timeline.filter(row=>row.clientActionId===published.clientActionId).length,1)
  }finally{await page.unroute(events,interrupt)}
  await open()
  const before=await toast()
  await page.context().setOffline(true)
  try{
    await tap(157,418)
    await capture('rich-roll-offline')
    assert.ok(!before.equals(await toast()),'The offline quote did not roll')
  }finally{await page.context().setOffline(false)}
  await open()
  await tap(145,490)
  await capture('rich-roll-table')
  assert.ok(!before.equals(await toast()),'The table did not roll')
  assert.deepEqual(await get(),baseline)
  assert.deepEqual(writes(),['POST /sessions/table/events','POST /sessions/table/events'])
}
