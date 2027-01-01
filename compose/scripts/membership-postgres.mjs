import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,players,shot,tap,actor}=await sessionFixture(origin,hero,'membership')
try{
  const {owner,peer,master,room,uuid}=await players()
  const player=peer.page
  const {chars}=await json(await player.request.get(origin+'/api/chars'))
  const charId=chars.find(c=>c.uuid===peer.id).id
  const {session}=await json(await master.request.get(room))
  const {version}=await json(await owner.page.request.get(actor))
  const {transfer}=await json(await owner.page.request.post(actor+'/item-transfers',{data:{
    sessionUuid:uuid,recipientCharUuid:peer.id,entryUid:'chalk',purpose:'transfer',source:'items',
    version,clientActionId:randomUUID(),
  }}))
  assert.equal(transfer.status,'pending')
  async function open(page){
    await page.setViewportSize({width:390,height:1180})
    const connected=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:20000})
    await page.goto(origin+'/sessions/'+uuid)
    await connected
    await page.waitForTimeout(1400)
  }
  await Promise.all([open(master),open(player)])
  await Promise.all([master,player].map(p=>tap(p,310,978)))
  await tap(master,108,31)
  const path=room+'/participants/'+charId
  async function submit(page,url,status){
    const [result]=await Promise.all([
      page.waitForResponse(r=>r.url()===url&&r.request().method()==='DELETE',{timeout:8000}),
      tap(page,286,641),
    ])
    assert.equal(result.status(),status)
    if(status===409)assert.match((await result.json()).desc,/передачи предметов/)
  }
  async function exclude(){
    await tap(master,349,856)
    await shot(master,'participant-menu')
    const area=await master.screenshot({clip:{x:24,y:670,width:114,height:490}})
    const danger=await master.evaluate(async base64=>{
      const image=new Image()
      image.src='data:image/png;base64,'+base64
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width;canvas.height=image.height
      const context=canvas.getContext('2d')
      context.drawImage(image,0,0)
      const pixels=context.getImageData(0,0,image.width,image.height).data
      const rows=[]
      for(let y=0;y<image.height;y++){
        let count=0
        for(let x=0;x<image.width;x++){
          const i=(y*image.width+x)*4
          if(pixels[i]>175 && pixels[i]>pixels[i+1]+65 && pixels[i]>pixels[i+2]+50) count++
        }
        if(count>=4)rows.push(y)
      }
      return rows.length>=5 ? rows[Math.floor(rows.length/2)] : null
    },area.toString('base64'))
    assert.notEqual(danger,null,'Missing exclusion action in the roster menu')
    await tap(master,88,670+danger)
  }
  const hidden=[]
  const panel=p=>p.screenshot({clip:{x:52,y:505,width:286,height:97}})
  await tap(player,92,569)
  await exclude()
  for(const [page,label,url] of [[player,'player',room+'/leave'],[master,'master',path]]){
    const before=await panel(page)
    await shot(page,label+'-confirm')
    await submit(page,url,409)
    await shot(page,label+'-blocked')
    if((await panel(page)).equals(before))hidden.push(label)
    await tap(page,10,366)
    if(page===master)await exclude()
    else await tap(player,92,569)
    if(!(await panel(page)).equals(before))hidden.push(label+' stale error')
    await tap(page,10,366)
  }
  // The sender also cannot replace its current membership via a second invitation.
  const second=await json(await master.request.post(origin+'/api/sessions',{data:{
    name:'Остров',systemId:1,sourceVersionId:1,
  }}))
  const destination=origin+'/api/sessions/'+second.uuid
  const other=await json(await master.request.get(destination))
  const sender=owner.page
  await sender.goto(origin+'/join/'+other.session.inviteCode)
  await sender.waitForTimeout(1700)
  await shot(sender,'move-offer')
  await tap(sender,140,345)
  await shot(sender,'move-confirm')
  const prompt=()=>sender.screenshot({clip:{x:51,y:380,width:282,height:80}})
  const approval=await prompt()
  const [blocked]=await Promise.all([
    sender.waitForResponse(r=>r.url()===destination+'/join'&&r.request().method()==='POST',{timeout:8500}),
    tap(sender,278,520),
  ])
  assert.equal(blocked.status(),409)
  assert.equal(blocked.request().postDataJSON().expectedSessionUuid,uuid)
  await sender.waitForTimeout(850)
  await shot(sender,'move-blocked')
  if((await prompt()).equals(approval))hidden.push('repeated approval')
  assert.equal((await json(await sender.request.get(room))).myCharUuid,hero)
  const result=await json(await player.request.post(origin+'/api/char/'+peer.id+'/item-transfers/'+transfer.id+'/resolve',
    {data:{decision:'reject'}}))
  assert.equal(result.transfer.status,'rejected')
  await master.waitForTimeout(1000)
  await exclude()
  await shot(master,'retry')
  const denied=player.waitForResponse(r=>r.url()===room&&r.status()===403,{timeout:10000})
  await Promise.all([submit(master,path,204),denied])
  await player.waitForTimeout(1200)
  await shot(player,'removed')
  await player.goto(origin+'/join/'+session.inviteCode)
  await player.waitForTimeout(1700)
  await shot(player,'invitation')
  const [joined]=await Promise.all([
    player.waitForResponse(r=>r.url()===room+'/join'&&r.request().method()==='POST',{timeout:8500}),
    tap(player,140,345),
  ])
  assert.equal(joined.status(),204)
  assert.deepEqual(joined.request().postDataJSON(),{charId,replaceExisting:false})
  await player.waitForURL(u=>u.href.endsWith('/char/'+peer.id))
  assert.equal((await json(await player.request.get(room))).myCharUuid,peer.id)
  await shot(player,'rejoined')
  assert.deepEqual(errors,[
    'peer 409 /api/sessions/'+uuid+'/leave',
    'guest 409 /api/sessions/'+uuid+'/participants/'+charId,
    'owner 409 /api/sessions/'+second.uuid+'/join',
    'peer 403 /api/sessions/'+uuid,
  ])
  assert.deepEqual(hidden,[],'Membership conflict was hidden or persisted after dismissal')
}finally{
  console.log(requests.join('\n'),errors)
  await browser.close()
}
