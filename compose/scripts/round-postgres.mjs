import assert from 'node:assert/strict'
import {sessionFixture,json} from './postgres-session.mjs'
import {playRounds} from './exchange-pair.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,players,shot,tap}=await sessionFixture(origin,hero,'round')
try{
  const {owner,peer,master,room,uuid}=await players()
  const checkHidden=async id=>{
    for(const page of [owner.page,peer.page,master]){
      const {events}=await json(await page.request.get(room+'/events'))
      const event=events.find(e=>e.id===id)
      assert.equal(event.data.senderReady,true)
      assert.equal(event.data.status,'choosing')
      assert.ok(!('senderChoice' in event.data)&&!('recipientChoice' in event.data))
    }
  }
  await playRounds({page:owner.page,receiver:peer.page,url:origin+'/',tap,senderId:hero,
    receiverId:peer.id,sessionId:uuid,checkHidden,
    capture:name=>shot(owner.page,name),shot:name=>shot(peer.page,'receiver-'+name)})
  assert.equal(requests.filter(r=>r.endsWith(' POST /api/char/'+hero+'/interactions')).length,4)
  assert.deepEqual(errors,[])
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
