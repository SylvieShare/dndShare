import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {sessionFixture,json} from './postgres-session.mjs'
import {redRollRecovery} from './prior-red-roll.mjs'

// Vue overwrites one actor-scoped key. Keep both databases across commands
// so a marker from a previous action cannot silently hide the next one.
const cases=[
  {kind:'initiative',title:'Инициатива',luck:1},
  {kind:'attack',title:'Пистолет',entryUid:'gun'},
  {kind:'damage',title:'Урон',entryUid:'gun'},
  {kind:'manufacture-medicine',title:'Препарат',entryUid:'pharma-speedheal'},
  {kind:'medicine',title:'Хирургия',mode:'surgery'},
  {kind:'check',title:'Проверка',skillKey:'handgun',skillUid:'hg',dv:13,modifier:-1},
  {kind:'role',title:'Подкрепление',roleKey:'lawman'},
  {kind:'interface',title:'Сканер',mode:'scanner'},
  {kind:'net-threat',title:'ЛЁД',targetNodeUid:'ice'},
  {kind:'injury',title:'Травма',location:'body'},
  {kind:'death',title:'Проверка смерти',sessionUuid:''},
]
const [origin,hero]=process.argv.slice(2)
const unsent=process.env.DND_TEST_RED_DELIVERY==='unsent'
const {browser,errors,login,shot,actor}=await sessionFixture(origin,hero,unsent?'prior-red-series-unsent':'prior-red-series')
try{
  const page=await login('owner')
  async function openAccount(){
    await page.goto(origin+'/account')
    await page.waitForSelector('canvas')
    await page.waitForSelector('#dnd-loading',{state:'detached'})
    await page.waitForTimeout(1700)
  }
  for(const input of cases){
    console.log('Recovering',input.kind)
    const before=await json(await page.request.get(actor))
    const packet={actionId:randomUUID(),version:before.version,sessionUuid:'62000000-0000-4000-8000-000000000010',...input}
    const receipt=unsent?null:await json(await page.request.post(actor+'/red-roll',{data:packet}))
    const committed=unsent?null:await json(await page.request.get(actor))
    await openAccount()
    const recovered=await redRollRecovery(page,origin+'/',label=>shot(page,input.kind+'-'+label),hero,packet,receipt)
    assert.equal(recovered.version,before.version+1)
    assert.equal(recovered.eventId>0,!!packet.sessionUuid)
    const after=await json(await page.request.get(actor))
    assert.equal(after.version,recovered.version)
    if(committed)assert.deepEqual(after,committed,input.kind)
    if(input.kind==='manufacture-medicine'){
      const doses=after.data.values.inventory.entries.filter(item=>item.key===packet.entryUid)
      assert.deepEqual(doses.map(item=>item.count),recovered.roll.success?[3]:[])
    }
    assert.deepEqual(errors,[])
  }
  // The stale action has never reached the server. It must not be rebased
  // onto the new sheet or overwrite the last successful receipt marker.
  const final=await json(await page.request.get(actor))
  const stale={...cases[0],actionId:randomUUID(),version:final.version-1}
  await openAccount()
  await redRollRecovery(page,origin+'/',label=>shot(page,'stale-'+label),hero,stale,null,false,409)
  assert.deepEqual(errors,['owner 409 '+new URL(actor).pathname+'/red-roll'])
  assert.deepEqual(await json(await page.request.get(actor)),final)
}finally{await browser.close()}
