export function configurePartySheet(data,alt){
  if(alt)Object.assign(data.hero,structuredClone(alt),{uuid:'hero',id:27})
  Object.assign(data.hero,{userId:8,publicVisible:false})
  Object.assign(data.party.session,{systemId:data.hero.sourceId,sourceVersionId:data.hero.sourceVersionId,
    systemName:data.hero.sourceName,rulesVersion:data.hero.sourceVersion})
  data.livePeers=true
  data.masterPair=true
}

// Separate browser contexts use different identities, one shared local room and real SSE sockets.
export function partyServer({party,hero,user,masterPair,playerSheet=false,partyChronicle=[],partyPendingChoices=[]}){
  const root='/sessions/table'
  const clients=new Set()
  const lead={...party.participants[0],version:hero.version,templateName:hero.templateName,data:hero.data,color:'#7c5cff'}
  const other={charId:42,charUuid:'mira',templateName:'DND5',version:1,canOpenSheet:true,
    data:{values:{name:'Мира',notes:'private-master-only',hp:{current:12,max:20}}},role:'Игрок'}
  let rows=[lead,other]
  const present=()=>rows.includes(lead)
  const roster=member=>rows.map(row=>member&&row===other?{
    ...row,canOpenSheet:false,data:{values:{name:row.data.values.name}}
  }:row)
  function push(client){
    const {member,res}=client
    if(member&&!present()){res.end();clients.delete(client);return}
    const fromSequence=client.sequence++
    const frame={roster:{sequence:client.sequence,fromSequence,data:roster(member),patches:[]}}
    if(!fromSequence&&partyChronicle.length)frame.chronicle={baseline:partyChronicle,pendingChoices:partyPendingChoices,events:[],updates:[]}
    res.write('event: update\ndata: '+JSON.stringify(frame)+'\n\n')
  }
  function notify(){for(const client of clients)push(client)}
  return (p,req,res,body,reply)=>{
    const member=playerSheet || req.headers['x-test-role']==='player'
    if(p==='/user/checkAuth'&&member)return reply({auth:true,user:{...user,id:8,roles:[],login:'Игрок'}})
    if(masterPair){
      if(p==='/chars')return reply({chars:member?[hero]:[],sessionsByChar:{}})
      if(!member && !present() && p.startsWith('/char/hero'))return reply({},403)
      if((p==='/char/hero/data' && req.method==='PATCH')||((p==='/char/hero/red-roll'||p===root+'/encounter/revive') && req.method==='POST'))res.once('finish',()=>{
        if(res.statusCode!==200)return
        lead.version=hero.version
        lead.data=hero.data
        notify()
      })
    }
    if(p==='/char/hero/sessions')return reply({sessions:present()?[party.session]:[]})
    if(p==='/fixture/hero-version'){
      hero.version++
      hero.data.values.name='Аделина II'
      lead.version=hero.version
      notify()
      return reply({version:hero.version})
    }
    if(p===root||p===root+'/live'){
      if(member&&!present())return reply({},403)
      if(p===root)return reply({...party,myRole:member?'player':'gm',myCharUuid:member?'hero':null,participants:roster(member)})
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      const client={member,res,sequence:0}
      clients.add(client)
      res.on('close',()=>clients.delete(client))
      push(client)
      return
    }
    if(p===root+'/leave'&&req.method==='DELETE'&&member)rows=rows.filter(r=>r!==lead)
    else if(p.startsWith(root+'/participants')&&!member){
      if(p===root+'/participants-order'&&req.method==='PATCH')
        rows=body.ids.map(id=>rows.find(r=>r.charId===id))
      else if(p===root+'/participants/27/color'&&req.method==='PATCH')lead.color=body.color
      else if(p===root+'/participants/27'&&req.method==='DELETE')rows=rows.filter(r=>r!==lead)
      else return false
    }else return false
    notify()
    return reply({},204)
  }
}
