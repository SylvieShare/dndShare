import assert from 'node:assert/strict'

// Use the same entry points as a restored, unsaved character. No authenticated server.
export function choiceFixture(data) {
  const item=id=>data.items.find(row=>row.id===id)
  data.types.push({id:2,name:'Снаряжение',countItems:2})
  const goods={...item(55),typeId:2,id:805,name:'Стрелы',data:{
    cost:{value:3,suggest_id:3},available_in_starting_shop:true,purchase_quantity:5,
    description:'В одной упаковке пять стрел.',
  }}
  data.items.push(goods,{...goods,id:806,name:'Тент',data:{...goods.data,cost:{value:200,suggest_id:3}}})
  item(50).data={feat_choice:{count:1}}
  item(51).data={spellcasting:{start_level:1,ability:6,cantrips_known:1,spells_known:1}}
  item(55).name='Атлет'
  item(55).data={choices:[{key:'ability',text:'Выберите характеристику',count:1,source:'inline',
    options:[{label:'Сила',value:1},{label:'Ловкость',value:2}],ability_bonus:1}]}
  item(53).data={description:'Проверка заклинания',lvl:0,classes:[51],time:{kind:'action'},range:{kind:'touch'}}
  data.items.push({...item(53),id:1053,name:'Свет',data:{...item(53).data,range:{kind:'self'}}})
}

export async function choiceSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/chars/new')
  await page.waitForTimeout(1400)
  async function localDraft(draft=null) {
    return page.evaluate(draft=>new Promise((resolve,reject)=>{
      const db=indexedDB.open('dndshare-compose',1)
      db.onerror=()=>reject(db.error)
      db.onsuccess=()=>{
        const tx=db.result.transaction('records',draft?'readwrite':'readonly')
        const store=tx.objectStore('records')
        const key='account:7:wizard:1'
        const op=draft?store.put(JSON.stringify(draft),key):store.get(key)
        tx.oncomplete=()=>{db.result.close();resolve(draft||JSON.parse(op.result))}
        tx.onerror=()=>reject(tx.error)
      }
    }),draft)
  }
  async function restore(step,extra={}) {
    await localDraft({version:'2014',editionId:1,step,name:'Тест',selected:{race:50,charClass:51},...extra})
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2600)
  }
  async function tap(x,y) {
    await page.mouse.click(x,y)
    await page.waitForTimeout(650)
  }
  await restore(1)
  await capture('wizard-feats')
  await tap(126,505)
  await capture('wizard-feat-config')
  await tap(82,741)
  assert.deepEqual((await localDraft()).choices||{},{})
  await tap(227,881)
  assert.deepEqual((await localDraft()).choices||{},{})
  await tap(126,505)
  await tap(90,795)
  await tap(325,881)
  const saved=await localDraft()
  assert.deepEqual(saved.choices.feats,['55'])
  assert.deepEqual(saved.choices['55|ability'],['2'])
  await capture('wizard-feat-saved')
  await tap(150,644)
  await tap(82,741)
  await tap(227,881)
  assert.deepEqual((await localDraft()).choices['55|ability'],['2'])
  await restore(2)
  await capture('wizard-spells')
  await tap(115,517)
  assert.deepEqual((await localDraft()).choices.cantrips,['53'])
  await tap(110,592)
  assert.deepEqual((await localDraft()).choices.cantrips,['53'])
  await tap(327,592)
  await capture('wizard-spell-details')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  assert.deepEqual((await localDraft()).choices.cantrips,['53'])
  await restore(6,{buyEquipment:true,wealth:{classKey:'bard',gold:125,rolls:[],multiplier:10}})
  await capture('wizard-products')
  await tap(341,550)
  assert.deepEqual((await localDraft()).cart||[],[])
  await tap(341,481)
  assert.equal((await localDraft()).cart[0]?.count,5)
  await tap(190,881)
  await tap(342,755)
  assert.equal((await localDraft()).cart[0]?.count,10)
  await capture('wizard-basket')
  await tap(315,881)
  await tap(203,216)
  await tap(165,495)
  assert.equal((await localDraft()).cart[0]?.count,10)
  await tap(203,216)
  await tap(264,495)
  const rolled=await localDraft()
  assert.equal(rolled.wealth.rolls.length,5)
  assert.equal(rolled.wealth.gold,rolled.wealth.rolls.reduce((sum,n)=>sum+n,0)*10)
  assert.deepEqual(rolled.cart||[],[])
  await capture('wizard-rerolled')
  await restore(5)
  await tap(259,275)
  await capture('wizard-alignment')
  await tap(84,358)
  assert.equal((await localDraft()).persona.alignment,'Законно-добрый')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2600)
  await tap(259,275)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(550)
  assert.equal((await localDraft()).persona.alignment,'Законно-добрый')
  assert.ok(!requests.includes('POST /chars'))
}
