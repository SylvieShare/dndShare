import assert from 'node:assert/strict'
import {sessionFixture} from './postgres-session.mjs'
import {playExchange} from './exchange-pair.mjs'

const [origin,hero,decision]=process.argv.slice(2)
const {browser,requests,errors,players,shot,tap}=await sessionFixture(origin,hero,'exchange-'+decision)
try{
  const {owner,peer}=await players()
  const capture=async(name,delay=0)=>{
    await owner.page.waitForTimeout(delay)
    await shot(owner.page,name)
  }
  await playExchange({page:owner.page,receiver:peer.page,url:origin+'/',tap,senderId:hero,
    recipientId:peer.id,reject:decision==='rejected',capture,shot:name=>shot(peer.page,'receiver-'+name)})
  assert.deepEqual(errors,['peer 503 /api/char/'+peer.id])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
