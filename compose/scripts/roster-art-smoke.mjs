import assert from 'node:assert/strict'

export function rosterArtFixture(data){
  const [player]=data.party.participants
  Object.assign(player,{color:'#57c794',version:1,templateName:'DND5'})
  player.data.values.lvl.exp=10
  const guard=data.battle.data.combatants[0]
  Object.assign(guard,{markerLetter:'A',iconColor:'#ffb464',position:'combat'})
  const gem={id:808,typeId:6,name:'Кристальный страж',data:{combat:{hp:12,ac:16}},
    svg:'<svg viewBox="0 0 64 64"><path fill="#94c6ff" d="M32 2L58 24L46 50L32 62L18 50L6 24Z"/><path fill="#4266ad" d="M6 24L32 62L21 23L32 2Z M58 24L32 62L43 23Z"/></svg>'}
  data.items.push(gem)
  for(const [index,name] of ['Север','Юг'].entries()){
    data.battle.data.combatants.push({...guard,uid:'crystal-'+index,itemId:gem.id,
      markerLetter:index?'C':'B',override:{name,hp:12},iconColor:'#729cf5',hpTemp:0,hpCurrent:index?0:12,
      position:'reserve',tieBreak:index+2})
  }
}

export async function rosterArtSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(600)}
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table?view=combat')
  await page.waitForSelector('canvas')
  await capture('roster-art-scene',1900)
  await tap(144,271)
  await capture('roster-art-reserve',900)
  await tap(38,478)
  await capture('roster-art-partial')
  await tap(87,386)
  await capture('roster-art-selected')
  await tap(278,386)
  await capture('roster-art-menu')
  await page.keyboard.press('Escape')
  for(const width of [320,834,1440,390]){
    await page.setViewportSize({width,height:915})
    await capture('roster-art-'+width,900)
  }
  await tap(278,386)
  await capture('roster-art-menu-return')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  await tap(350,385)
  await capture('roster-art-cleared')
  assert.ok(!requests.some(r=>r.includes('PATCH ')||r.includes('GET /char/')))
}
