// Separate player credentials, one in-memory room. No real account or data.
export function exchangeServer({courier,mailRoom,user}){
  const peer={...structuredClone(courier),uuid:'peer',id:34,userId:8,version:1}
  peer.data.values.name='Мирра'
  peer.data.values.money.amounts[72]=5
  peer.data.values.items={equipped:[],sections:[{id:'bag',items:[],slots:{}}]}
  const streams=new Set(),receipts=new Map()
  const events=[]
  let offer
  const participants=viewer=>[courier,peer].map(sheet=>({
    charUuid:sheet.uuid,charId:sheet.id,version:sheet.version,templateName:sheet.templateName,
    canOpenSheet:viewer===sheet,data:viewer===sheet?sheet.data:{values:{name:sheet.data.values.name}},
  }))
  function frame(client){
    const fromSequence=client.sequence++
    const update={roster:{sequence:client.sequence,fromSequence,data:participants(client.viewer),patches:[]},
      chronicle:{events,updates:[]}}
    client.res.write('event: update\ndata: '+JSON.stringify(update)+'\n\n')
  }
  function broadcast(){for(const client of streams)frame(client)}
  return (p,req,res,body,reply)=>{
    const viewer=req.headers['x-test-role']==='recipient'?peer:courier
    const base='/char/'+viewer.uuid
    if(p==='/user/checkAuth')return reply({auth:true,user:{...user,id:viewer.userId,roles:[]}})
    if(p==='/chars')return reply({chars:[viewer],sessionsByChar:{[viewer.uuid]:[mailRoom.session]}})
    if(p==='/sessions/mail')return reply({...mailRoom,myCharUuid:viewer.uuid,participants:participants(viewer)})
    if(p==='/sessions/mail/live'){
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      const client={res,viewer,sequence:0}
      streams.add(client)
      res.on('close',()=>streams.delete(client))
      frame(client)
      return
    }
    if(!p.startsWith('/char/'))return false
    if(p.split('/')[2]!==viewer.uuid)return reply({},403)
    if(p===base)return reply(viewer)
    if(p===base+'/sessions')return reply({sessions:[mailRoom.session]})
    if(p===base+'/interactions')return reply({events:[],hasMore:false})
    if(p===base+'/item-transfers' && req.method==='GET')
      return reply({transfers:offer?.status==='pending'?[offer]:[]})
    if(req.method!=='POST')return false
    const decision=viewer===peer && p===base+'/item-transfers/88/resolve'
    if(!decision && (!body.clientActionId||body.sessionUuid!=='mail'))return reply({},400)
    const token=decision?'resolve:88':body.clientActionId
    const previous=receipts.get(token)
    if(previous)return previous.data===JSON.stringify(body)&&previous.path===p?reply(previous.result):reply({},409)
    const complete=result=>{
      receipts.set(token,{result,data:JSON.stringify(body),path:p})
      broadcast()
      reply(result)
    }
    const event={id:900+events.length,authorUserId:courier.userId,recipientUserId:peer.userId,
      sessionOwnerUserId:9,actorName:'Аврора',clientActionId:body.clientActionId}
    if(decision){
      if(offer?.status!=='pending'||!['accept','reject'].includes(body.decision))return reply({},409)
      const accepted=body.decision==='accept'
      const owner=accepted?peer:courier
      const bag=owner.data.values.items.sections[0]
      bag.slots[offer.entry.uid]=bag.items.length
      bag.items.push(offer.entry)
      owner.version++
      offer={...offer,status:accepted?'accepted':'rejected'}
      const eventData=events.find(e=>e.id===offer.eventId).data
      eventData.status=offer.status
      return complete({transfer:offer})
    }
    if(viewer!==courier||body.recipientCharUuid!==peer.uuid||body.version!==courier.version)return reply({},409)
    if(p===base+'/money-transfers'){
      const {amount,currencyId}=body
      if(currencyId!==72||!Number.isSafeInteger(amount)||amount<1||amount>courier.data.values.money.amounts[72])return reply({},400)
      courier.data.values.money.amounts[72]-=amount
      peer.data.values.money.amounts[72]+=amount
      courier.version++
      peer.version++
      const row={...event,type:'money_transfer',action:'Передача денег',data:{senderCharUuid:'courier',
        recipientCharUuid:'peer',senderName:'Аврора',recipientName:'Мирра',currencyId,amount,currencyName:'Кроны'}}
      events.push(row)
      return complete({event:row})
    }
    if(p===base+'/item-transfers'){
      const bag=courier.data.values.items.sections[0]
      const entry=bag.items.find(row=>row.uid===body.entryUid)
      if(!entry||offer||body.source!=='items'||body.purpose!=='transfer')return reply({},409)
      bag.items=bag.items.filter(row=>row!==entry)
      delete bag.slots[entry.uid]
      courier.version++
      offer={id:88,eventId:event.id,senderCharUuid:'courier',recipientCharUuid:'peer',
        senderName:'Аврора',recipientName:'Мирра',itemName:entry.override.name,source:'items',purpose:'transfer',entry,status:'pending'}
      events.push({...event,type:'item_transfer',action:'Передача предмета',
        data:{status:offer.status,purpose:offer.purpose,source:{name:offer.itemName},count:offer.entry.count,
          senderName:offer.senderName,recipientName:offer.recipientName}})
      return complete({transfer:offer})
    }
    return false
  }
}
