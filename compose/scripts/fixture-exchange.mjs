// Separate player credentials, one in-memory room. No real account or data.
export function exchangeServer({courier,mailRoom,user}){
  const peer={...structuredClone(courier),uuid:'peer',id:34,userId:8,version:1}
  peer.data.values.name='Мирра'
  peer.data.values.money.amounts[72]=5
  peer.data.values.items={equipped:[],sections:[{id:'bag',items:[],slots:{}}]}
  const streams=new Set(),receipts=new Map()
  const events=[]
  const moves=new Map()
  const active=row=>row.type==='rps_challenge'&&['pending','choosing'].includes(row.data.status)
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
    if(p===base+'/interactions'&&req.method==='GET'){
      const query=new URL(req.url,'http://127.0.0.1').searchParams
      const partner=viewer===peer?courier:peer
      if(query.get('sessionUuid')!=='mail'||(query.has('peer')&&query.get('peer')!==partner.uuid))return reply({},403)
      const rows=events.filter(row=>row.type==='rps_challenge'||row.type==='chat_message').reverse()
      const before=Number(query.get('before'))||Infinity
      const page=query.has('peer')?rows.filter(row=>row.id<before):rows.filter(row=>active(row)||
        (row.type==='chat_message'&&row.recipientUserId===viewer.userId))
      return reply({events:page.slice(0,50),hasMore:page.length>50})
    }
    if(req.method==='POST'&&p.startsWith(base+'/interactions/')&&p.endsWith('/resolve')){
      const row=events.find(event=>event.id===Number(p.split('/').at(-2)))
      if(!row||!active(row))return reply({},409)
      const data=row.data,decision=body.decision
      const sender=viewer.uuid===data.senderCharUuid
      if(decision==='accept'&&!sender&&data.status==='pending')data.status='choosing'
      else if((decision==='cancel'&&sender)||(decision==='decline'&&!sender)){
        data.status=sender?'cancelled':'declined'
        delete data.senderReady
        delete data.recipientReady
        moves.delete(row.id)
      }else if(data.status==='choosing'&&['rock','paper','scissors'].includes(decision)){
        const pair=moves.get(row.id)??{}
        const role=sender?'sender':'recipient'
        if(pair[role])return reply({},409)
        pair[role]=decision
        data[role+'Ready']=true
        moves.set(row.id,pair)
        if(pair.sender&&pair.recipient){
          data.status='completed'
          data.senderChoice=pair.sender
          data.recipientChoice=pair.recipient
          if(pair.sender!==pair.recipient){
            const beats={rock:'scissors',scissors:'paper',paper:'rock'}
            data.winnerCharUuid=beats[pair.sender]===pair.recipient?data.senderCharUuid:data.recipientCharUuid
          }
          moves.delete(row.id)
        }
      }else return reply({},409)
      data.resolvedByUserId=viewer.userId
      broadcast()
      return reply({event:row})
    }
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
    if(p===base+'/interactions'){
      const partner=viewer===peer?courier:peer
      if(body.recipientCharUuid!==partner.uuid||!['chat_message','rps_challenge'].includes(body.type))return reply({},400)
      const game=body.type==='rps_challenge'
      if(game&&events.some(active))return reply({},409)
      const event={id:900+events.length,authorUserId:viewer.userId,recipientUserId:partner.userId,
        sessionOwnerUserId:9,actorName:viewer.data.values.name,clientActionId:token,type:body.type,
        action:game?'Камень / ножницы / бумага':'Сообщение',
        data:{senderCharUuid:viewer.uuid,recipientCharUuid:partner.uuid,
          senderName:viewer.data.values.name,recipientName:partner.data.values.name,
          ...(game?{status:'pending'}:{message:body.message})}}
      events.push(event)
      return complete({event})
    }
    const event={id:900+events.length,authorUserId:courier.userId,recipientUserId:peer.userId,
      sessionOwnerUserId:9,actorName:'Аврора',clientActionId:body.clientActionId}
    if(decision){
      if(offer?.status!=='pending'||!['accept','reject'].includes(body.decision))return reply({},409)
      const accepted=body.decision==='accept'
      const owner=accepted?peer:courier
      const bag=owner.data.values.items.sections[0]
      const entry=structuredClone(offer.entry)
      if(accepted){
        entry.uid='transfer-'+offer.id
        entry.proficient=false
        entry.stat_suggest_id=null
        for(const key of ['attuned','bonus_transfer','selected_target','weapon_use'])delete entry.params?.magic?.[key]
      }
      bag.items.push(entry)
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
