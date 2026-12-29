// Synthetic session isolated from all ordinary fixture events. Commands are
// validated against the same target IDs and revision returned to the UI.
export function ritualFixture(){
  const victim={kind:'character',charUuid:'hero',key:'char:hero',name:'Аделина'}
  const other={kind:'npc',npcUid:'bat',encounterId:12,key:'npc:12:bat',name:'Летучая мышь'}
  const cast={revision:0,instances:2,projectile:1,range:60,chain:{trigger:'always',unique:'hit',origin:'previous',distance:15},
    table:{sides:8},hits:[{status:'target',attack:{parts:[{sides:20,rolls:[5,20],keptIndex:1}],total:26}}],requests:{}}
  const event={id:740,type:'dice_roll',sessionOwnerUserId:7,authorUserId:12,actorName:'Аврора',
    action:'Призматический луч',data:{attackRoll:true,sequence:cast}}
  const replies=new Map()
  return function(req,res,path,body,reply,base){
    if(path==='/sessions/ritual')return reply({...base,session:{...base.session,uuid:'ritual',name:'Магическая дуэль'}})
    if(path==='/sessions/ritual/timers'&&req.method==='GET')return reply({timers:[],serverTime:Date.now()})
    if(path==='/sessions/ritual/live'){
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      const first={roster:{sequence:1,fromSequence:0,data:base.participants},chronicle:{baseline:[event],events:[],updates:[]}}
      res.write('event: update\ndata: '+JSON.stringify(first)+'\n\n')
      const timer=setInterval(()=>res.write(': heartbeat\n\n'),10000)
      res.on('close',()=>clearInterval(timer))
      return
    }
    if(path.endsWith('/save-targets'))return reply({targets:[
      {...victim,hp:{current:21,max:29,temp:0},snapshot:{rulesVersion:'2014',values:{DEX:{value:16}}}},
      {...other,hp:{current:4,max:7,temp:2},snapshot:{combatant:{override:{ac:15}},item:{combat:{ac:12}}}},
    ]})
    if(path.endsWith('/events'))return reply({events:[event]})
    if(req.method!=='POST' || !body.clientActionId)return reply({},400)
    const previous=replies.get(body.clientActionId)
    if(previous)return previous===JSON.stringify(body)?reply({event}):reply({},409)
    const hit=cast.hits.at(-1)
    if(path.endsWith('/events/740/sequence')){
      if(body.revision!==cast.revision || cast.finished)return reply({},409)
      if(body.action==='target' && hit.status==='target'){
        if(!hit.attack)hit.attack={total:10,parts:[{sides:20,rolls:[4]}]}
        hit.target=body.target.charUuid==='hero'?victim:other
        hit.status='attack'
      }else if(body.action==='hit' && hit.status==='attack'){
        Object.assign(hit,{status:'choice',critical:body.critical,choices:[{id:1,value:2},{id:2,value:4}],
          result:{total:9,parts:[{sides:8,rolls:[2,4,2,1]}]}})
      }else if(body.action==='type' && hit.status==='choice' && body.typeId===2){
        Object.assign(hit,{status:'ready',damageRoll:true,damageType:{id:2,label:'Холод'},canContinue:true})
      }else if(body.action==='next' && hit.canContinue){
        cast.hits.push({status:'target',jump:true})
      }else if(body.action==='miss' && hit.status==='attack')hit.status='miss'
      else if(body.action==='projectile' && cast.projectile===1){
        cast.projectile=2
        cast.hits.push({status:'target'})
      }else if(body.action==='finish')cast.finished=true
      else return reply({},400)
      cast.requests[body.clientActionId]=JSON.stringify(body)
      cast.revision++
    }else if(path.endsWith('/impacts') && body.eventId===740 && body.sequenceIndex===0 &&
        body.targets[0].target.charUuid==='hero' && !cast.hits[0].impacts){
      cast.hits[0].impacts=[{key:victim.key,total:9,hpLost:7,before:{current:21,temp:2},after:{current:14,temp:0}}]
    }else return reply({},400)
    replies.set(body.clientActionId,JSON.stringify(body))
    return reply({event})
  }
}
