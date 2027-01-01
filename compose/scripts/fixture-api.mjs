import {exchangeServer} from './fixture-exchange.mjs'
import {partyServer} from './fixture-party.mjs'
import {fixtureData} from './fixture-data.mjs'
import {ritualFixture} from './fixture-sequence.mjs'
import {fixtureStreams} from './fixture-streams.mjs'
import {applyDocumentPatches} from './fixture-patch.mjs'

// Synthetic contract data for the local Compose smoke tests. Never connects to a real account.
export function fixtureApi(signedIn = false, {thumbnail,chronicle=[],historyStream,configure,beforeSheetReceipt,recordSheetEvents=false,revokeResource=false} = {}) {
  let excluded=false
  const ritual=ritualFixture()
  const data=fixtureData(thumbnail)
  configure?.(data)
  let {
    context,user,sources,types,items,spark,concentration,values,hero,portrait,runner,glossary,challenge,
    lucky,veiled,relic,concurrent,apprentice,nextItemId,skye,rested,pupil,elixir,potion,application,
    doseRoll,courier,mailRoom,letters,unread,offers,heroes,formulaEvents,receipts,chapter,party,
    battle,graph,scenes,blocks,world,materials,presentation,arch,box,mesh,digest,textures,map,
    sessionMap,reports,adminUsers,runs,occurrences,journal,worlds,tunes,albums,tags,sound,albumOrder,
    playUrl,tutorials,uploads,flatMap,mapDisplay,show,tabletop,
  }=data
  const {handle:direct,refresh,creationIcons}=fixtureStreams(data)
  const peers=data.exchangePeers?exchangeServer(data):data.livePeers?partyServer(data):null
  const publication={...structuredClone(map),id:'catalogue',name:'Крепость на берегу',owned:false,author:'Ирина',
    publishedAt:'2026-10-10',rating:4.5,ratingCount:2,myRating:0,subscribed:false}
  const copies=[],snapshots=[]
  const requests = []
  const timers=[]
  const sheetHistory=new Map()
  const personalJournals=new Map()
  const wordIcons=new Map()
  const creations=new Map()
  let outgoing=[]
  function resolveCast(){
    if(!concentration || outgoing.length!==2)throw Error('Missing active group cast')
    concentration.effects=[
      {uid:'hero-light',effectId:190,name:'Покров',target:{kind:'character',charUuid:'hero',name:'Аделина'}},
      {uid:'guard-light',effectId:190,name:'Покров',target:{kind:'npc',npcUid:'guard',name:'Страж',letter:'Б',color:'#f5b767',
        svg:'<svg viewBox="0 0 24 24"><path d="M12 1L22 6L20 16L12 23L4 16L2 6Z"/></svg>'}},
    ]
    outgoing=[]
  }
  async function handle(req,res) {
    const url=new URL(req.url,'http://127.0.0.1')
    const p=url.pathname.slice(4).replace(/^\/sessions\/ritual\/(music|presentation|encounter)$/,'/sessions/table/$1')
    requests.push(req.method+' '+p)
    if(signedIn && data.handbookScenario && await data.handbookScenario(url,req,reply))return
    if(await direct(p,req,res,signedIn,reply)!==false)return
    if(p==='/suggest/1/88/svg' && req.method==='POST'){
      const word=glossary.find(w=>w.id===88)
      if(!signedIn||!word||word.userId!==user.id)return reply({},401)
      const parts=[]
      for await (const chunk of req)parts.push(chunk)
      const bytes=Buffer.concat(parts).toString()
      const svg=bytes.match(/<svg [^]*?<\/svg>/)?.[0]
      if(!svg||!bytes.includes('image/svg+xml'))return reply({},400)
      wordIcons.set(42,svg)
      return reply({svg_id:42})
    }
    // A transport chunk can end in the middle of a UTF-8 character.
    req.setEncoding('utf8')
    let raw=''
    for await(const b of req)raw+=b
    const body=raw?JSON.parse(raw):{}
    function reply(data, code=200){
      res.writeHead(code,{'Content-Type':'application/json','Cache-Control':'no-store'})
      res.end(JSON.stringify(data))
    }
    if(peers&&peers(p,req,res,body,reply)!==false)return
    if(p==='/user/checkAuth') return reply(signedIn?{auth:true,user}:{auth:false})
    if(p==='/user/auth'||p==='/user/registration'){
      signedIn=body.login==='demo' && body.password==='demo'
      return reply(signedIn?{auth:true,user}:{auth:false})
    }
    if(p==='/user/logout'){signedIn=false;return reply({},204)}
    if(p==='/sources') return reply({sources})
    if(p==='/build-info')return reply({version:'test'})
    if(p==='/text')return reply({texts:[]})
    if(p==='/inventory/icon-presets')return reply({presets:[]})
    if(p==='/cyberpunk-red/catalogue')return reply({items:[
      ...(data.extraRedItems??[]),
      {id:90,typeId:20,name:'Линия',data:{red_key:'cyberware-neural-link',red_kind:'cyberware',facts:{price:500,slots:5,foundation:true,cyberCategory:'neuralWare',humanity:7,humanityRoll:'2d6'}}},
      {id:91,typeId:20,name:'Интерфейсные разъёмы',data:{red_key:'cyberware-interface-plugs',red_kind:'cyberware',facts:{price:500,size:1,cyberCategory:'neuralWare',humanity:7,humanityRoll:'2d6'}}},
      {id:92,typeId:20,name:'Световая татуировка',data:{red_key:'cyberware-light-tattoo',red_kind:'cyberware',facts:{price:100,size:1,cyberCategory:'fashionware',humanity:0,humanityRoll:'0'}}},
      {id:88,typeId:20,name:'Кибердека',data:{red_key:'cyberdeck-test',red_kind:'cyberdeck',facts:{price:150,slots:5}}},
      {id:89,typeId:20,name:'Защита',data:{red_key:'program-armor',red_kind:'program',facts:{price:50,size:1,rez:7,programClass:'defender'}}},
      {id:87,typeId:20,name:'Куртка',data:{red_key:'clothing-jacket',red_kind:'clothing',facts:{price:50}}},
    ]})
    if(p==='/templates') return reply({templates:[{id:1,name:'DND5'},{id:2,name:'VTM20'},{id:3,name:'CYBERPUNK_RED'}]})
    if(p==='/item-types') return reply({types})
    if(p==='/content-sources') return reply({sources:data.contentSources??items[0].contentSources})
    if(p==='/suggest/search'){
      const q=url.searchParams.get('q').toLowerCase()
      return reply({items:glossary.filter(r=>(r.value+' '+r.code).toLowerCase().includes(q)),types:[{id:1,name:'Языки'}]})
    }
    const reviewType = p.match(/^\/suggest\/(\d+)(?:\/items)?$/)?.[1]
    if(data.reviewSuggests?.[reviewType])return reply({items:data.reviewSuggests[reviewType]})
    if(p==='/suggest/types')return reply({items:data.dictionaryTypes??[{id:1,name:'Языки'}]})
    if(p==='/suggest/batch')return reply({items:{1:[{id:1,typeId:1,value:'Общий'}],
      3:[{id:3,typeId:3,value:'Лёгкие доспехи'}],12:[{id:5,typeId:12,value:'Холод'}],...data.reviewSuggests}})
    if(p==='/suggest/24')return reply({items:[{id:24,typeId:24,value:'Помощь',code:'help',desc:'Описание действия.'}]})
    const wordPath=p.match(/^\/suggest\/1\/(\d+)(\/make-base)?$/)
    if(wordPath){
      const index=glossary.findIndex(row=>row.id===Number(wordPath[1]))
      if(index<0)return reply({},404)
      const word=glossary[index]
      const curator=user.roles.includes('HANDBOOK_ADMIN')
      if(!signedIn||(!curator&&word.userId!==user.id))return reply({},401)
      if(wordPath[2]&&req.method==='POST'){
        if(!curator)return reply({},403)
        delete word.userId
        return reply(word)
      }
      if(req.method==='DELETE'){glossary.splice(index,1);return reply({},204)}
      if(req.method==='PUT'){
        if(body.svgChanged){
          if(body.svgId!=null&&!wordIcons.has(body.svgId))return reply({},400)
          word.svgId=body.svgId
          word.svg=wordIcons.get(body.svgId)??null
        }
        for(const key of ['value','desc','color','code'])word[key]=body[key]
        return reply(word)
      }
      return reply({},405)
    }
    const creation=req.method==='PUT' && p.match(/^\/handbook\/creations\/([0-9a-f-]{36})\/(items|suggest\/1)$/)
    if(creation && !signedIn)return reply({},401)
    const keyForCreate=creation && user.id+'/'+creation[1]
    const command=creation && creation[2]+' '+JSON.stringify(body)
    if(creation && creations.has(keyForCreate)){
      const saved=creations.get(keyForCreate)
      const rows=creation[2]==='items'?items:glossary
      const row=rows.find(r=>r.id===saved.id && r.userId===user.id)
      return row && saved.command===command ? reply(row) : reply({},409)
    }
    function created(row){
      if(creation)creations.set(keyForCreate,{command,id:row.id})
      return reply(row)
    }
    if(creation?.[2]==='suggest/1'||p==='/suggest/1'&&req.method==='POST'&&signedIn){
      const row={...body,id:Math.max(87,...glossary.map(w=>w.id))+1,typeId:1,userId:user.id}
      glossary.push(row)
      return created(row)
    }
    if(p==='/suggest/1')return reply({items:glossary})
    if(creation?.[2]==='items'||p==='/items'&&signedIn&&req.method==='POST'){
      while(items.some(row=>row.id===nextItemId)) nextItemId++
      const id=nextItemId++
      const row={id,name:body.name,userId:user.id,typeId:body.typeId,data:body.data,changedAt:'2026-12-01T00:00:00.123456Z',
        compatibility:body.compatibility,contentSources:[]}
      items.push(row)
      return created(row)
    }
    if(p==='/items/151'&&signedIn&&req.method==='PUT'){
      const target=items.find(r=>r.id===151)
      if(!target||target.userId!==user.id)return reply({},403)
      Object.assign(target,body)
      return reply({},204)
    }
    if(p==='/items/117'&&signedIn&&req.method==='PUT'){
      const target=items.find(r=>r.id===117)
      if(!target)return reply({},404)
      if(url.searchParams.has('expectedVersion') && url.searchParams.get('expectedVersion')!==target.changedAt)
        return reply({desc:'stale version'},409)
      Object.assign(target,body)
      return reply({},204)
    }
    if(p==='/items/117'&&signedIn&&req.method==='DELETE'){
      const index=items.findIndex(r=>r.id===117)
      if(index===-1)return reply({},404)
      items.splice(index,1)
      return reply({},204)
    }
    if(p.startsWith('/items')){
      const q=url.searchParams.get('q')?.toLowerCase()||''
      const type=Number(url.searchParams.get('typeId'))
      const ids=url.searchParams.get('ids')?.split(',').map(Number)
      return reply({items:items.filter(i=>(!ids||ids.includes(i.id))&&(!type||i.typeId===type)&&(i.name+' '+i.nameEn).toLowerCase().includes(q))})
    }
    if(p==='/error-reports'&&req.method==='POST'){
      if(!body.element?.selector||!body.description||!body.pageUrl)return reply({},400)
      const row={...body,id:102,status:'OPEN',approved:false}
      reports.unshift(row)
      return reply({id:102},201)
    }
    if(!signedIn && !(req.method==='GET' && p.startsWith('/public/sessions/')))return reply({},401)
    if(p==='/admin-panel/users')return reply({users:adminUsers})
    if(p==='/admin-panel/users/8/roles'&&req.method==='POST'){
      adminUsers[0].roles.push(body.role)
      return reply({},200)
    }
    if(p==='/admin-panel/logs')return reply({logs:[{id:1,type:'Error',path:'/maps',desc:'Тестовая ошибка'}]})
    if(p==='/admin-panel/jobs')return reply({runs})
    if(p==='/admin-panel/jobs/available')return reply({jobs:[{code:'recount',name:'Пересчитать',description:'Обновить счётчики'}]})
    if(p==='/admin-panel/error-reports'||p==='/error-report-review/reports')return reply({reports})
    if(p==='/admin-panel/error-reports/101/messages'&&req.method==='POST'){
      const row=reports.find(r=>r.id===101)
      row.waitingForAnswer=false
      row.messages.push({id:2,sender:'ADMIN',message:body.message})
      return reply(row.messages.at(-1),201)
    }
    if(p==='/account/tutorials' && req.method==='GET')return reply({tutorials})
    if(p==='/account/tutorials' && req.method==='PUT'){
      tutorials=tutorials.filter(t=>!(t.flowId===body.flowId&&t.device===body.device&&t.sourceKey===body.sourceKey))
      tutorials.push(body)
      return reply(body)
    }
    if(p==='/account/tutorials/reset' && req.method==='POST'){
      tutorials=tutorials.filter(t=>!(t.flowId===body.flowId&&t.device===body.device&&t.sourceKey===body.sourceKey))
      return reply({},204)
    }
    if(p==='/account/storage')return reply({fileCount:3,usedBytes:44000,unknownFileCount:1,
      breakdown:[{kind:'image',label:'Изображения',count:2,bytes:12000},{kind:'music',label:'Музыка',count:1,bytes:32000}],
      files:[{id:1,source:'images',kind:'image',name:'Башня на холме',fileSize:12000},
             {id:2,source:'images',kind:'image',name:'Мастерская'},
             {id:1,source:'tracks',kind:'music',name:'Ночной берег',fileSize:32000}]})
    if(p==='/account/game-context'){
      const source=sources.find(s=>s.versions.some(v=>v.id===body.sourceVersionId))
      user.gameContext={sourceId:source.id,sourceName:source.name,sourceVersionId:body.sourceVersionId,version:source.versions.find(v=>v.id===body.sourceVersionId).version}
      return reply({gameContext:user.gameContext})
    }
    const operation=req.method==='PUT' && p.match(/^\/chars\/creation\/([a-f0-9-]{36})$/i)
    if(operation || (p==='/chars'&&req.method==='POST')){
      if(!signedIn)return reply({},401)
      const marker=operation && 'creation:'+user.id+':'+operation[1]
      const previous=marker&&receipts.get(marker)
      if(previous)return previous.raw===raw&&heroes.has(previous.result.uuid)?reply(previous.result):reply({},409)
      const source=sources.find(s=>s.versions.some(v=>v.id===body.sourceVersionId))
      const templateName=['','DND5','VTM20','CYBERPUNK_RED'][body.templateId]
      if(!source || !templateName || !body.data?.values)return reply({},400)
      const charId=27+heroes.size, uuid='test-'+charId
      const {iconImageUploadId,...sheet}=body
      if(iconImageUploadId!=null && (!uploads.has(iconImageUploadId)||creationIcons.get(iconImageUploadId)!==user.id))
        return reply({type:'BadRequestException',desc:'Неизвестная иконка персонажа'},400)
      const icon=iconImageUploadId!=null
        ? {iconImageId:iconImageUploadId,iconImageUrl:'/api/storage/images/'+iconImageUploadId} : {}
      heroes.set(uuid,{...sheet,...icon,uuid,id:charId,userId:user.id,version:1,templateName,sourceId:source.id,
        sourceName:source.name,sourceVersion:source.versions.find(v=>v.id===body.sourceVersionId).version})
      if(marker)receipts.set(marker,{raw,result:{uuid,charId}})
      return reply({uuid,charId})
    }
    if(p==='/chars' && data.revokeViewer)return reply({chars:[...heroes.values()].filter(c=>c.userId===user.id),sessionsByChar:{}})
    if(p==='/chars')return reply({chars:[...heroes.values()],sessionsByChar:{hero:[{name:party.session.name,uuid:'table'}]}})
    const key=p.split('/')[2]
    // Deliberately absent from /chars, so warm-link tests cannot prefill the cold sheet.
    const entry=key==='cold-runner'?{...runner,id:9317,uuid:key}:
      key==='training'?data.training:key==='portrait'?portrait:key==='relic'?relic:key==='veiled'?veiled:key==='rested'?rested:key==='skye'?skye:key==='pupil'?pupil:key==='elixir'?elixir:key==='challenge'?challenge:key==='concurrent'?concurrent:key==='apprentice'?apprentice:key==='lucky'?lucky:key==='courier'?courier:heroes.get(key)
    if(entry && p==='/char/'+key && req.method==='DELETE' && key.startsWith('copy-')){
      heroes.delete(key)
      return reply({},204)
    }
    if(data.revokeViewer && key==='hero' && req.method==='GET'){
      if(p==='/char/hero/version')hero.publicVisible=false
      if(!hero.publicVisible)return reply({},401)
    }
    if(entry && p==='/char/'+key+'/version' && req.method==='GET')return reply({version:entry.version})
    if(entry && p==='/char/'+key && req.method==='GET')return reply(entry)
    if(p==='/char/elixir/sessions')return reply({sessions:[party.session]})
    if(p==='/char/elixir/item-transfers' && req.method==='GET')
      return reply({transfers:application?.status==='pending'?[application]:[]})
    if(req.method==='POST' && ['/char/elixir/usable-use','/char/elixir/item-transfers'].includes(p)){
      const id=body.clientActionId
      if(!id)return reply({},400)
      if(receipts.has(id))return reply(receipts.get(id))
      if(body.version!==entry.version||body.entryUid!=='tonic'||body.source!=='items')return reply({},409)
      const bottle=entry.data.values.items.sections[0].items.find(r=>r.uid==='tonic')
      if(!bottle||bottle.count<1)return reply({},409)
      const own=p.endsWith('/usable-use')
      if(own&&body.optionKey!=='heal')return reply({},400)
      if(!own && (body.purpose!=='use'||body.sessionUuid!=='table'||body.recipientCharUuid!=='dm'||body.optionKey!=='shield'))
        return reply({},400)
      bottle.count--
      if(!bottle.count)entry.data.values.items.sections[0].items=entry.data.values.items.sections[0].items.slice(1)
      entry.version++
      if(own)entry.data.values.hp.current+=doseRoll.applied
      else application={id:501,eventId:610,itemName:potion.name,source:'items',status:'pending',
        senderName:'Веста',senderCharUuid:'elixir',addressedToDm:true,recipientCharUuid:'',recipientName:'Мастер',
        purpose:'use',application:{name:potion.name,option:'shield',temporaryHp:'1d6',effects:[],note:'До отдыха'}}
      const receipt=own?{result:{healing:doseRoll,effects:[],note:'Хранить в тени.'}}:{transfer:structuredClone(application)}
      receipts.set(id,receipt)
      return reply(receipt)
    }
    if(p==='/sessions/table/application-targets')return reply({targets:[
      {kind:'character',charUuid:'hero',name:'Аделина',hp:{current:21,max:29,temp:2}},
      {kind:'npc',npcUid:'npc-1',encounterId:72,name:'Страж',letter:'А',hp:{current:12,max:12,temp:2}}]})
    if(p==='/sessions/table/events/610/application' && req.method==='POST'){
      if(!application||body.decision!=='accept'||body.target.kind!=='npc'||body.target.npcUid!=='npc-1'||body.target.encounterId!==72)
        return reply({},409)
      if(application.status==='pending'){
        application.status='accepted'
        application.resolvedTarget={...body.target,name:'Страж'}
        application.applicationResult={temporaryHp:{formula:'1d6',dice:[5],total:5,applied:3},effects:[],note:'До отдыха'}
        const npc=battle.data.combatants.find(row=>row.uid==='npc-1')
        if(npc)npc.hpTemp=5
      }
      return reply({transfer:application})
    }
    if(p==='/sessions/mail')return reply(mailRoom)
    if(p==='/sessions/mail/occurrences'&&req.method==='GET')return reply({occurrences:[]})
    if(p==='/sessions/mail/live'){
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      const first={roster:{sequence:1,fromSequence:0,data:mailRoom.participants,patches:[]},chronicle:{events:[],updates:[]}}
      res.write('event: update\ndata: '+JSON.stringify(first)+'\n\n')
      const timer=setInterval(()=>res.write(': heartbeat\n\n'),10000)
      res.on('close',()=>clearInterval(timer))
      return
    }
    if(p==='/char/courier/money-transfers' && req.method==='POST') {
      if(receipts.has(body.clientActionId))return reply(receipts.get(body.clientActionId))
      if(!body.clientActionId||body.sessionUuid!=='mail'||body.recipientCharUuid!=='peer'||
        body.version!==courier.version||!Number.isSafeInteger(body.amount)||body.amount<1)return reply({},409)
      const amounts=courier.data.values.money.amounts
      if(!(amounts[body.currencyId]>=body.amount))return reply({},409)
      amounts[body.currencyId]-=body.amount
      courier.version++
      const result={event:{id:977,type:'money_transfer',clientActionId:body.clientActionId,
        data:{senderCharUuid:'courier',recipientCharUuid:body.recipientCharUuid,currencyId:body.currencyId,amount:body.amount}}}
      receipts.set(body.clientActionId,result)
      return reply(result)
    }
    if(p==='/char/courier/sessions')return reply({sessions:[mailRoom.session]})
    if(p==='/char/courier/item-transfers' && req.method==='POST') {
      if(receipts.has(body.clientActionId))return reply(receipts.get(body.clientActionId))
      const weapon=body.source==='weapon'
      if(!body.clientActionId||body.sessionUuid!=='mail'||body.recipientCharUuid!==(weapon?'dm':'peer')||body.purpose!=='transfer'||
        body.version!==courier.version||!['weapon','items'].includes(body.source))return reply({},409)
      const bag=courier.data.values.items.sections[0]
      const entries=weapon?courier.data.values.weapon:bag.items
      const entry=entries.find(e=>e.uid===body.entryUid)
      if(!entry)return reply({},409)
      if(weapon)courier.data.values.weapon=entries.filter(e=>e!==entry)
      else {bag.items=entries.filter(e=>e!==entry);delete bag.slots[entry.uid]}
      courier.version++
      const transfer={id:weapon?89:88,eventId:weapon?803:802,senderCharUuid:'courier',recipientCharUuid:weapon?'':'peer',
        addressedToDm:weapon,senderName:'Аврора',recipientName:weapon?'Мастер':'Мирра',
        itemName:entry.override?.name??'Клинок',source:body.source,purpose:'transfer',entry,status:'pending'}
      offers.push(transfer)
      receipts.set(body.clientActionId,{transfer})
      return reply({transfer})
    }
    if(p==='/char/courier/item-transfers' && req.method==='GET')return reply({transfers:offers})
    if(p==='/char/courier/item-transfers/81/resolve' && req.method==='POST') {
      const previous=receipts.get('courier:81')
      if(previous)return previous.decision===body.decision?reply({transfer:previous.transfer}):reply({},409)
      if(!offers.length||!['accept','reject'].includes(body.decision))return reply({},409)
      const transfer=offers.shift()
      if(body.decision==='accept'){
        courier.data.values.items.sections[0].items.push({uid:'map',item_id:null,override:{name:transfer.itemName},count:1,params:{}})
        courier.version++
      }
      const resolved={...transfer,status:body.decision==='accept'?'accepted':'rejected'}
      receipts.set('courier:81',{decision:body.decision,transfer:resolved})
      return reply({transfer:resolved})
    }
    if(p==='/char/courier/interactions' && req.method==='GET') {
      if(url.searchParams.get('sessionUuid')!=='mail')return reply({},403)
      return reply({events:url.searchParams.has('peer')?letters:unread?letters.filter(row=>row.id===403):[],hasMore:false})
    }
    if(p==='/char/courier/interactions/read' && req.method==='POST'){
      if(body.sessionUuid!=='mail'||body.peerUuid!=='peer'||body.throughId!==403)return reply({},409)
      unread=false
      return reply({},204)
    }
    if(p==='/char/courier/interactions' && req.method==='POST'){
      if(body.recipientCharUuid!=='peer'||body.sessionUuid!=='mail'||!body.clientActionId)return reply({},409)
      if(!letters.some(row=>row.clientActionId===body.clientActionId))letters.unshift({id:410,type:body.type,
        clientActionId:body.clientActionId,actorName:'Аврора',data:{senderCharUuid:'courier',
        recipientCharUuid:'peer',message:body.message,status:'pending'}})
      return reply({event:letters[0]})
    }
    if(entry && p==='/char/'+key+'/item-transfers')return reply({transfers:outgoing.filter(t=>t.senderCharUuid===key)})
    if(entry && p==='/char/'+key+'/interactions')return reply({events:[],hasMore:false})
    if(entry && (p==='/char/'+key+'/journal' || p==='/char/'+key+'/journals')){
      if(!signedIn)return reply({},401)
      const owner=entry.userId===user.id
      const create=req.method==='POST' && p.endsWith('/journals')
      if(create && !owner)return reply({},403)
      if(!create && (req.method!=='GET'||!p.endsWith('/journal')))return reply({},405)
      const identity=user.id+':'+key
      if(create && !personalJournals.has(identity)){
        personalJournals.set(identity,{uuid:'diary-'+key,name:body.name?.trim()||'Личный дневник',
          kind:'personal',sections:[],graph:{revision:1}})
      }
      const book=owner?personalJournals.get(identity)??null:null
      return reply({sources:book?[{uuid:book.uuid,kind:book.kind,name:book.name}]:[],journal:book,
        canSelectSource:owner,canEdit:!!book},create?201:200)
    }
    if(key==='veiled' && p==='/char/veiled/concentration' && req.method==='GET')
      return reply({concentration:{id:'b941ba17-b445-4fee-ad36-c815ea7832db',name:spark.name,spellId:96,effects:[]}})
    if(entry && p==='/char/'+key+'/concentration' && req.method==='GET')return reply({concentration})
    if(entry && req.method==='POST' && (p==='/char/'+key+'/spell-cast'||p==='/char/'+key+'/concentration')){
      if(receipts.has(body.clientActionId))return reply(receipts.get(body.clientActionId))
      if(!body.clientActionId||body.version!==entry.version)return reply({},409)
      let result={transfers:[]}
      if(p.endsWith('spell-cast')){
        if(body.spellId!==96||body.castLevel!==1||body.entryKey!=='spark')return reply({},400)
        const targets=body.targets??[]
        if(!body.manual && !body.creationKey){
          const links=spark.data.status_effects??[]
          if(links.length && !links.some(l=>l.key===body.optionKey))return reply({},400)
          if(new Set(targets).size!==targets.length || targets.length+body.dmCount>(spark.data.application_targets?.count??1))return reply({},400)
          if(targets.includes('self'))result.self={effects:[],note:'Свет'}
          for(const who of [...targets.filter(t=>t!=='self'),...Array(body.dmCount).fill('dm')]){
            const player=party.participants.find(p=>p.charUuid===who)
            if(!player && who!=='dm')return reply({},404)
            result.transfers.push({id:770+result.transfers.length,eventId:870+result.transfers.length,senderCharUuid:key,purpose:'use',
              status:'pending',addressedToDm:who==='dm',recipientName:player?.data?.values?.name??'Мастер',
              recipientCharUuid:who==='dm'?'':who})
          }
        }
        if(body.creationKey){
          const recipe=spark.data.item_creation.find(r=>r.key===body.creationKey)
          if(!recipe || body.targets.length!==1 || body.targets[0]!=='self' || body.createdCount<1 || body.createdCount>3)return reply({},400)
          const output=recipe.outputs[0]
          const created={uid:'created',itemId:output.item,name:items.find(i=>i.id===output.item).name,count:body.createdCount,duration:output.duration}
          entry.data.values.items.sections[0].items.push({uid:created.uid,item_id:output.item,count:created.count})
          result.self={createdItems:[created]}
        }
        outgoing=result.transfers
        if(body.spendSlot)entry.data.values.spells.slot_pools[body.pool][0].used++
      }
      concentration=body.endId||body.creationKey?null:{id:'90cb50e9-38d4-40ab-812a-1e4ffb2b364d',name:spark.name,spellId:96,effects:[]}
      if(p.endsWith('/concentration'))result={concentration}
      entry.version++
      receipts.set(body.clientActionId,result)
      return reply(result)
    }
    if(excluded && p==='/char/hero/sessions')return reply({sessions:[]})
    if(entry && p==='/char/'+key+'/sessions')return reply({sessions:['hero','challenge','lucky','veiled'].includes(key)?[party.session]:[]})
    if(entry && p==='/char/'+key+'/snapshot-copy' && req.method==='POST') {
      if(entry.userId!==user.id)return reply({},404)
      if(!body.clientActionId||!body.data?.values)return reply({},400)
      const action='snapshot:'+key+':'+body.clientActionId
      const previous=receipts.get(action)
      if(previous)return previous.raw===raw?reply(previous.result):reply({},409)
      if(body.baseVersion!==entry.version)return reply({},409)
      const uuid='snapshot-'+heroes.size
      const {iconImageId,iconImageUrl,...source}=structuredClone(entry)
      heroes.set(uuid,{...source,id:heroes.size+500,uuid,version:1,data:body.data,publicVisible:false})
      const result={uuid}
      receipts.set(action,{raw,result})
      return reply(result)
    }
    if(entry && p==='/char/'+key+'/clone' && req.method==='POST') {
      const uuid='copy-'+key
      heroes.set(uuid,{...structuredClone(entry),id:999,uuid})
      return reply({uuid})
    }
    if(entry && p==='/char/'+key+'/edition' && req.method==='PUT'){
      if(!body.confirmed||body.version!==entry.version||!key.startsWith('copy-'))return reply({},409)
      const version=sources.find(s=>s.id===entry.sourceId)?.versions.find(v=>v.id===body.sourceVersionId)
      if(!version)return reply({},400)
      entry.sourceVersionId=version.id
      entry.sourceVersion=version.version
      entry.version++
      return reply(entry)
    }
    if(entry && ['hero','challenge','lucky','veiled'].includes(key) && req.method==='POST' && p==='/char/'+key+'/dice-roll'){
      const id=body.clientActionId
      if(receipts.has(id))return reply(receipts.get(id))
      if(!id||body.version!==entry.version||body.sessionUuid!=='table'||!body.prepared?.request)return reply({},409)
      const plan=body.prepared
      if(body.patches?.length){
        if(body.before?.length!==body.patches.length)return reply({},400)
        entry.data=applyDocumentPatches(structuredClone(entry.data),body.patches)
        entry.version++
      }
      const dice=plan.mode==='normal'?[14]:[3,14]
      const selected=plan.mode==='disadvantage'?3:14
      const bonus=plan.flat+plan.bonusTotal
      if(body.statusSave){
        const {before,success,failure,dc}=body.statusSave
        if(JSON.stringify(entry.data.values.states)!==JSON.stringify(before))return reply({},409)
        entry.data.values.states=selected+bonus>=dc?success:failure
        entry.version++
      }
      const result={version:entry.version,eventId:308,roll:{title:plan.request.title,mode:plan.mode,rolls:dice,selected,
        bonus,total:selected+bonus,expression:'d20',karmicDice:{before:0,after:-0.4}}}
      if(plan.request.kind==='initiative' && plan.request.eventData?.sheetInitiative){
        const actor=party.participants.find(p=>p.charUuid===key)
        if(actor){
          let row=battle.data.combatants.find(r=>r.charId===actor.charId)
          if(!row){
            row={uid:'p-'+actor.charId,type:'player',charId:actor.charId,charUuid:key,position:'reserve',surprised:false,tieBreak:0}
            battle.data.combatants.push(row)
          }
          if(row.position==='reserve')row.initiative=result.roll.total
          battle.data.sheetInitiativeCursor=result.eventId
        }
      }
      receipts.set(id,result)
      return reply(result)
    }
    if(key==='skye' && req.method==='POST' && p==='/char/skye/red-roll'){
      if(receipts.has(body.actionId))return reply(receipts.get(body.actionId))
      if(body.version!==entry.version || !body.actionId)return reply({},409)
      const net=entry.data.values.netrunning
      if(body.kind!=='interface'||!net.connected)return reply({},400)
      if(body.mode==='backdoor' && body.targetNodeUid==='entry' && net.actionsRemaining>0){
        net.nodes[0].unlocked=true
        net.actionsRemaining--
      }else if(body.mode==='virus' && net.nodeUid==='archive' && net.virus?.spent===net.virus?.required){
        net.virus.spent=0
      }else return reply({},400)
      const result={version:++entry.version,roll:{total:13,base:4,dice:[9],success:true,title:body.title,dv:body.dv}}
      receipts.set(body.actionId,result)
      return reply(result)
    }
    if(entry && entry.templateName==='CYBERPUNK_RED' && (key==='runner'||data.masterPair && key==='hero') &&
        req.method==='POST' && p==='/char/'+key+'/red-roll'){
      if(data.masterPair && req.headers['x-test-role']!=='player' && body.sessionUuid!=='table')return reply({},403)
      if(receipts.has(body.actionId))return reply(receipts.get(body.actionId))
      if(body.version!==entry.version || !body.actionId)return reply({},409)
      entry.data.values.luck.current-=body.luck||0
      const result={version:++entry.version,roll:{total:16,dice:[6],base:10,title:body.title,luckSpent:body.luck||0}}
      if(data.redChecks && body.kind==='role' && body.roleKey==='rockerboy'){
        result.roll={title:body.title,base:4,dice:[1,8],critical:'failure',expression:'1d10+4',total:-3,
          dv:body.dv,success:false,luckSpent:body.luck||0}
      }
      if(data.redChecks && body.kind==='injury'){
        const injury=data.extraRedItems.find(r=>r.data.facts.location===body.location&&r.data.facts.injuryRoll===7)
        const health=entry.data.values.health
        health.injuries=[...(health.injuries||[]),{uid:body.actionId,key:injury.data.red_key}]
        result.roll={title:injury.name,base:0,dice:[3,4],diceSides:6,expression:'2d6',total:7,effect:injury.data.description}
      }
      if(data.masterPair && body.kind==='death'){
        const health=entry.data.values.health
        Object.assign(result.roll,{dice:[10],base:health.deathSavePenalty,total:10+health.deathSavePenalty,success:false})
        health.deathSavePenalty++
        health.dead=true
      }
      receipts.set(body.actionId,result)
      return reply(result)
    }
    if(entry && p==='/char/'+key+'/history'){
      const before=Number(url.searchParams.get('before'))||Infinity
      return reply({changes:(sheetHistory.get(key)??[]).filter(row=>row.id<before).slice(0,50)})
    }
    if(entry && p==='/char/'+key+'/data'){
      if(revokeResource && key==='hero' && body.metadata?.some(m=>m.events?.some(e=>e.type==='resource_used'))){
        excluded=true
        return reply({},403)
      }
      const fingerprint=key+':'+body.mutationId
      if(receipts.has(fingerprint)){
        const prior=receipts.get(fingerprint)
        return prior.raw===raw?reply(prior.receipt):reply({},400)
      }
      if(!body.mutationId||!Array.isArray(body.patches))return reply({},400)
      if(body.baseVersion!==entry.version)return reply({},409)
      try { entry.data=applyDocumentPatches(structuredClone(entry.data),body.patches) }
      catch { return reply({},400) }
      const receipt={fromVersion:entry.version,version:++entry.version,mutationId:body.mutationId,patches:body.patches}
      receipts.set(fingerprint,{receipt,raw})
      const change={...receipt,id:receipt.version,authorUserId:user.id,metadata:body.metadata??[]}
      sheetHistory.set(key,[change,...(sheetHistory.get(key)??[])])
      if(recordSheetEvents && key==='hero'){
        for(const event of (body.metadata??[]).flatMap(m=>m.events??[])){
          if(event.sessionUuid!=='table')continue
          chronicle.push({...event,id:900+chronicle.length,actorName:entry.data.values.name,authorUserId:7,
            sessionOwnerUserId:7,createdAt:new Date(Date.UTC(2026,11,27,10,0,chronicle.length)).toISOString()})
        }
      }
      if(beforeSheetReceipt && await beforeSheetReceipt(key,receipt)==='disconnect'){
        res.destroy()
        return
      }
      return reply(receipt)
    }
    if(p==='/handbook/sync'){
      if(!signedIn)return reply({},401)
      const dnd=url.searchParams.get('sourceId')==='1'
      const rows=dnd?items:[]
      return reply({protocol:1,full:true,hasMore:false,serverTime:'2026-01-01',cursor:'head',
        entries:rows.map(item=>({item,id:item.id,changedAt:item.changedAt ?? "2026-01-01",revision:1,deleted:false})),
        metadata:dnd?{types,books:data.contentSources??items[0].contentSources,suggestTypes:data.dictionaryTypes??[{id:1,name:'Языки'}],suggests:{
          1:glossary,3:[{id:3,typeId:3,value:'Лёгкие доспехи'}],12:[{id:5,typeId:12,value:'Холод'}],
          24:[{id:24,typeId:24,value:'Помощь',code:'help',desc:'Описание действия.'}],...data.reviewSuggests,
        }}:{},visibleIds:rows.map(item=>item.id)})
    }
    if(p==='/sessions')return reply({sessions:[party]})
    if(p==='/suggest/12')return reply({items:[{id:1,typeId:12,value:'Огонь'},{id:2,typeId:12,value:'Холод'}]})
    if(p==='/sessions/ritual'||p.startsWith('/sessions/ritual/'))return ritual(req,res,p,body,reply,party)
    if(p==='/sessions/table')return reply(party)
    if(p==='/sessions/table/live') {
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      const first={roster:{sequence:1,fromSequence:0,data:party.participants,patches:[]},connectedScreens:2,
        chronicle:{baseline:application?[{id:610,type:'item_transfer',actorName:'Веста',
          sessionOwnerUserId:7,action:'Применение · Настой прилива',data:application}]:chronicle,events:[],updates:[]}}
      res.write('event: update\ndata: '+JSON.stringify(first)+'\n\n')
      if(historyStream){
        historyStream.connections.push({
          after:url.searchParams.get('after'),
          send:chronicle=>res.write('event: update\ndata: '+JSON.stringify({chronicle})+'\n\n'),
          disconnect:()=>res.end(),
          closed:()=>res.destroyed || res.writableEnded,
        })
      }
      const timer=setInterval(()=>res.write(': heartbeat\n\n'),10000)
      res.on('close',()=>clearInterval(timer))
      return
    }
    if(p==='/sessions/table/save-targets'||p==='/sessions/table/impacts') {
      const targets=[{kind:'character',charUuid:'hero',name:'Аделина',hp:{...hero.data.values.hp,max:29}},
        ...battle.data.combatants.filter(row=>row.type==='npc'&&row.position!=='dead').map(row=>({
          kind:'npc',npcUid:row.uid,encounterId:72,name:row.override.name,
          hp:{current:row.hpCurrent,max:row.override.hp,temp:row.hpTemp??0}
        }))]
      if(p.endsWith('/save-targets')){
        if(data.redTargets){
          targets[0]={kind:'character',charUuid:'hero',name:'Астра',snapshot:runner.data}
          for(const row of targets.slice(1))row.snapshot={combatant:battle.data.combatants.find(c=>c.uid===row.npcUid)}
        }
        return reply({targets})
      }
      if(req.method!=='POST'||!body.clientActionId||!Number.isInteger(body.amount)||body.amount<1||body.amount>100000||
         !Array.isArray(body.targets)||body.targets.length>50)return reply({},400)
      const receiptKey='damage:'+body.clientActionId
      if(receipts.has(receiptKey)){
        const prior=receipts.get(receiptKey)
        return prior.raw===raw?reply(prior.result):reply({},400)
      }
      const picked=body.targets.map(({target:t})=>targets.find(r=>r.kind===t.kind&&
        (r.kind==='npc'?r.npcUid===t.npcUid&&r.encounterId===t.encounterId:r.charUuid===t.charUuid)))
      if(!picked.length||picked.some(t=>!t)||new Set(picked).size!==picked.length)return reply({},400)
      const impacts=picked.map(target=>{
        const npc=target.kind==='npc'
        const key=npc?'npc:72:'+target.npcUid:'char:hero'
        const before=target.hp, absorbed=Math.min(before.temp,body.amount)
        const after={...before,current:Math.max(0,before.current-body.amount+absorbed),temp:before.temp-absorbed}
        const record={key,before,after,absorbed,total:body.amount,target,action:'Урон из боя',createdAt:'2026-12-27T18:24:00Z',
          damage:[{label:'Урон',applied:body.amount}]}
        if(npc) {
          const row=battle.data.combatants.find(r=>r.uid===target.npcUid)
          row.hpCurrent=after.current
          row.hpTemp=after.temp
          ;(row.impactHistory??=[]).push(record)
        }else Object.assign(hero.data.values.hp,{current:after.current,temp:after.temp})
        return record
      })
      battle.version++
      const result={event:{id:345,type:'damage_applied',clientActionId:body.clientActionId,data:{impacts}}}
      receipts.set(receiptKey,{raw,result})
      if(data.interruptImpact){
        // Device-only scenario. A later hit lands after commit but before the GM can recover the receipt.
        data.interruptImpact=false
        hero.data.values.hp.current-=4
        return reply({message:'Нет подтверждения'},503)
      }
      return reply(result)
    }
    if(data.masterPair && p==='/sessions/table/encounter/revive' && req.method==='POST'){
      if(req.headers['x-test-role']==='player')return reply({},403)
      if(!body.clientActionId || body.charUuid!=='hero')return reply({},400)
      const key='return:'+body.clientActionId
      const prior=receipts.get(key)
      if(prior)return prior.raw===raw?reply(prior.result):reply({},409)
      const row=battle.data.combatants.find(row=>row.uid===body.uid && row.type==='player')
      if(row?.position!=='dead'||battle.version!==body.baseVersion||hero.version!==body.characterVersion)return reply({},409)
      row.position=row.defeatedOnScene?'combat':'reserve'
      delete row.defeatedOnScene
      battle.data.turnIndex=body.turnIndex
      if(body.hp>0){
        const {health,hp}=hero.data.values
        if(health)Object.assign(health,{current:body.hp,dead:false,deathSavePenalty:0})
        else Object.assign(hp,{current:body.hp,ds_success:0,ds_failure:0})
        hero.version++
      }
      const result={clientActionId:body.clientActionId,version:++battle.version,characterVersion:hero.version}
      receipts.set(key,{raw,result})
      return reply(result)
    }
    if(p==='/sessions/table/encounter') {
      if(req.method==='GET')return reply(battle)
      if(req.method!=='PATCH' || !body.mutationId || !Array.isArray(body.patches))return reply({},400)
      if(receipts.has(body.mutationId))return reply(receipts.get(body.mutationId))
      if(body.baseVersion!==battle.version)return reply({},409)
      try { battle.data=applyDocumentPatches(structuredClone(battle.data),body.patches) }
      catch { return reply({},400) }
      const result={fromVersion:battle.version,version:++battle.version,mutationId:body.mutationId,patches:body.patches}
      receipts.set(body.mutationId,result)
      return reply(result)
    }
    if(p==='/public/sessions/DEMO/encounter')return reply({active:battle.data.active,round:battle.data.round,
      combatants:battle.data.combatants.filter(c=>c.position==='combat').map(c=>({uid:c.uid,name:c.override?.name||'Аделина'}))})
    if(p==='/sessions/table/settings' && req.method==='PATCH'){
      const [group,field]=body.key.split('.')
      party.session.settings??={}
      party.session.settings[group]??={}
      party.session.settings[group][field]=body.value
      return reply({},204)
    }
    if(p==='/sessions/table/chapter-graph')return reply(graph)
    const link=p.match(/^\/sessions\/table\/chapter-edges(?:\/(\d+))?$/)
    if(link){
      const id=Number(link[1])
      const row=graph.edges.find(e=>e.id===id)
      if(req.method==='DELETE'&&row){
        graph.edges=graph.edges.filter(e=>e.id!==id)
        return reply({},204)
      }
      if(!['POST','PATCH'].includes(req.method)||body.arcId!==5||body.fromChapterId===body.toChapterId||
        ![body.fromChapterId,body.toChapterId].every(i=>graph.chapters.some(c=>c.id===i)))return reply({},400)
      if(req.method==='PATCH'&&row){Object.assign(row,body);return reply(row)}
      if(req.method!=='POST'||row)return reply({},404)
      const created={id:Math.max(0,...graph.edges.map(e=>e.id))+1,...body}
      graph.edges.push(created)
      return reply(created)
    }
    if(p==='/sessions/table/chapters/1/scene-graph')return reply(scenes)
    if(p==='/sessions/table/scenes/11/block-graph')return reply(blocks)
    if(p==='/sessions/table/scenes/11/items' && req.method==='POST'){
      const created={id:100+blocks.items.length,sceneId:11,positionX:body.x,positionY:body.y,
        title:body.title,type:body.type,data:body.data,materialId:body.materialId,width:body.width}
      blocks.items.push(created)
      return reply(created,201)
    }
    if(p.startsWith('/sessions/table/scenes/11/items/') && req.method==='PATCH'){
      const record=blocks.items.find(r=>r.id===Number(p.split('/').pop()))
      if(!record || body.type)return reply({},400)
      if(body.dataChanged)record.data=body.data
      if(body.materialChanged)record.materialId=body.materialId
      if(body.title!=null)record.title=body.title
      if(body.width!=null)record.width=Math.min(640,Math.max(220,body.width))
      return reply(record)
    }
    if(p==='/sessions/table/world'){
      for(const rows of [world.locations,world.npcs,world.quests,materials])
        for(const row of rows??[])row.editVersion??='fixture-v1'
      return reply(world)
    }
    if(p==='/session-images')return reply({images:[]})
    if(p==='/sessions/table/materials'&&req.method==='GET')return reply({materials:materials.map(row=>({editVersion:'fixture-v1',...row}))})
    const entity=p.match(/^\/sessions\/table\/(locations|npcs|quests|materials)(?:\/(\d+))?(\/move)?$/)
    if(entity && req.method!=='GET') {
      const [,section,id,move]=entity
      const catalog={...world,materials}, list=catalog[section],type=section.slice(0,-1)
      let row=list.find(r=>r.id===Number(id))
      if(!row && req.method!=='POST')return reply({},404)
      if(id && !move && url.searchParams.has('expectedVersion') && url.searchParams.get('expectedVersion')!==(row.editVersion??'fixture-v1'))
        return reply({desc:'stale version'},409)
      if(move){
        if(section!=='locations'||req.method!=='PATCH')return reply({},400)
        const rest=list.filter(item=>item!==row&&(item.parentLocationId??null)===body.parentLocationId)
        const before=rest.findIndex(item=>item.id===body.beforeLocationId)
        row.parentLocationId=body.parentLocationId
        rest.splice(before<0?rest.length:before,0,row)
        rest.forEach((item,index)=>item.sortOrder=index)
      } else {
        if(req.method==='POST'){
          row={id:100+list.length,sortOrder:list.length,scenarioUsages:[]}
          list.push(row)
        }
        if(req.method==='DELETE')list.splice(list.indexOf(row),1)
        else Object.assign(row,body)
        if(section==='materials'){
          row.assetUrl=row.kind==='video'?'https://storage.yandexcloud.net/dndshare/fixtures/clip.webm':
            row.assetId?'https://dndshare.ru/api/storage/images/'+row.assetId:''
        }
        for(const [key,items] of Object.entries(catalog)){
          if(key==='scenes')continue
          for(const other of items){
            if(other===row)continue
            other.relations=(other.relations??[]).filter(link=>link.type!==type||link.id!==row.id)
            const link=row.relations?.find(r=>r.type===key.slice(0,-1)&&r.id===other.id)
            if(link&&req.method!=='DELETE')other.relations.push({type,id:row.id,note:link.note})
          }
        }
      }
      return reply(section==='materials'?row:{world,id:row.id})
    }
    if(p==='/sessions/table/presentation'){
      if(req.method==='PUT'){
        const {expectedRevision,expectedMaterialVersion,...next}=body
        if(expectedRevision!=null&&expectedRevision!==presentation.revision)return reply({},409)
        const selected=materials.find(m=>m.id===next.materialId)
        if(expectedMaterialVersion!=null&&(!selected||expectedMaterialVersion!==(selected.editVersion??'fixture-v1')))return reply({},409)
        presentation={...next,revision:presentation.revision+1}
        refresh('/public/sessions/DEMO/presentation/events')
      }
      return reply(presentation)
    }
    if(p==='/public/sessions/SHOW/presentation')return reply({...show,timers:[],serverTime:Date.now()})
    if(data.turns && p==='/public/sessions/SHOW/encounter'){
      const {round,combatants,turnIndex}=battle.data
      const {health,identity}=hero.data.values
      return reply({active:true,round,currentUid:combatants[turnIndex].uid,combatants:[
        {uid:'p-27',type:'player',name:identity.handle,health:{current:health.current,maximum:40,label:'Ранен'},
          states:health.conditions.filter(c=>c.key==='prone').map(()=>({name:'Лёжа',code:'red:prone'}))},
        {uid:'wolf',type:'npc',name:'Волк',health:{current:12,maximum:12,label:'Здоров'},states:[]}
      ],graveyard:[]})
    }
    if(p==='/public/sessions/SHOW/encounter')return reply(tabletop)
    if(p==='/public/sessions/DEMO/presentation'){
      const {materialId,material:privateMaterial,displayCode,...state}=presentation
      const screen={...state,sessionName:party.session.name,timers:timers.filter(row=>row.broadcast),serverTime:Date.now()}
      if(state.visible&&state.mode==='material'){
        const source=materialId===44
          ? {id:44,kind:'video',name:'Проверка',assetUrl:'https://storage.yandexcloud.net/dndshare/fixtures/clip.webm'}
          : materials.find(m=>m.id===materialId)
        if(source){
          const {id,kind,name,caption,content,noteStyle,assetUrl}=source
          screen.material={id,kind,name,caption,content,noteStyle,assetUrl}
        }
      }
      return reply(screen)
    }
    if(p==='/sessions/table/timers'){
      if(!signedIn||party.myRole!=='gm')return reply({},403)
      const serverTime=Date.now()
      if(req.method==='GET')return reply({timers,serverTime})
      if(req.method!=='POST'||!body.description?.trim()||!Number.isInteger(body.durationMs)||
        body.durationMs<5000||body.durationMs>86400000||typeof body.broadcast!=='boolean')return reply({},400)
      if(timers.length>=12)return reply({},409)
      const timer={...body,id:timers.length+1,remainingMs:body.durationMs,endsAt:serverTime+body.durationMs,
        paused:false,completed:false,changedAt:serverTime}
      timers.push(timer)
      refresh('/public/sessions/DEMO/presentation/events')
      return reply({timer,serverTime})
    }
    if(p==='/sessions/table/map-images'&&req.method==='POST') {
      const png=uploads.get(body.imageId)
      if(!png||!body.name||body.width<2||body.width>160)return reply({},400)
      const pixelWidth=png.readUInt32BE(16),pixelHeight=png.readUInt32BE(20)
      const cellPixels=pixelWidth/body.width
      flatMap={id:'flat',name:body.name,revision:1,document:{version:2,kind:'image',width:body.width,
        height:Math.max(2,Math.ceil(pixelHeight/cellPixels)),grid:{visible:true},zones:[],tiles:[],objects:[],areas:[],
        image:{id:body.imageId,pixelWidth,pixelHeight,cellPixels,offsetX:0,offsetY:0,url:'/api/sessions/table/map-images/flat'}},
        state:{fog:true,defaultVisibility:'hidden',tokens:[],objects:{},zones:{}}}
      return reply(flatMap,201)
    }
    if(flatMap&&(p==='/sessions/table/map-images/flat'||p==='/public/sessions/FLAT/map-images/flat')){
      res.writeHead(200,{'Content-Type':'image/png','Cache-Control':'no-store'})
      return res.end(uploads.get(flatMap.document.image.id))
    }
    if(flatMap&&p==='/public/sessions/FLAT/map'){
      const player=structuredClone(flatMap)
      player.document.image.url='/api/public/sessions/FLAT/map-images/flat'
      return reply({display:{visible:true,mapId:'flat'},map:player})
    }
    if(p==='/sessions/table/map-display'&&req.method==='PUT'){
      if(body.revision!==mapDisplay.revision||body.mapId!=='copy')return reply({},409)
      mapDisplay={...body,revision:mapDisplay.revision+1}
      refresh('/public/sessions/DEMO/map-events')
      refresh('/sessions/table/map-events')
      return reply(mapDisplay)
    }
    if(p==='/sessions/table/maps' && req.method==='POST'){
      const source=[publication,map,...copies].find(row=>row.id===body.mapId)
      if(!source || !(source.owned||source.subscribed))return reply({},403)
      const snapshot={...structuredClone(sessionMap),id:'snapshot-'+(snapshots.length+1),name:source.name,
        document:structuredClone(source.document),source:{id:source.id,name:source.name},revision:1}
      snapshots.push(snapshot)
      refresh('/sessions/table/map-events')
      return reply(snapshot)
    }
    if(p==='/sessions/table/maps')return reply({maps:[sessionMap,flatMap,...snapshots].filter(Boolean),display:mapDisplay})
    if(p==='/sessions/table/global-maps'){
      if(req.method==='GET')return reply({maps:worlds})
      const {imageId,name}=body
      if(!uploads.has(imageId)||!name)return reply({},400)
      for(const row of worlds)row.current=false
      const world={id:'atlas'+imageId,revision:1,name,imageId,imageUrl:'/api/storage/images/'+imageId,current:true,routes:[]}
      worlds.push(world)
      return reply(world)
    }
    if(req.method==='PATCH' && (p==='/sessions/table/maps/copy'||p==='/sessions/table/maps/flat'||p.startsWith('/sessions/table/global-maps/'))){
      const target = p.endsWith('/copy')?sessionMap:p.endsWith('/flat')?flatMap:worlds.find(row=>row.id===p.split('/').pop())
      if(!target||target.revision!==body.baseVersion)return reply({},409)
      try { Object.assign(target,applyDocumentPatches(structuredClone(target),body.patches)) }
      catch { return reply({},400) }
      return reply({fromVersion:target.revision,version:++target.revision,mutationId:body.mutationId,patches:body.patches})
    }
    if(p==='/sessions/table/occurrences'){
      if(req.method==='POST'){
        const {number,name,date}=body
        if(occurrences.some(row=>row.number===number))return reply({},409)
        occurrences.push({number,name,date,id:13,sectionId:16,entryCount:0,changedAt:'2026-01-01T10:00:00Z'})
        journal.sections.push({id:16,occurrenceId:13,title:name,date,events:[]})
      }
      return reply({occurrences})
    }
    if(p==='/sessions/table/journal')return reply({journal,canEdit:true,canManage:true})
    if(p==='/journals/journal-a/settings'&&req.method==='PATCH') {
      journal.playersCanEdit=body.playersCanEdit
      return reply({journal,canEdit:true,canManage:true})
    }
    if(p==='/journals/journal-a/sections/16/entries'&&req.method==='POST'){
      if(body.expectedGraphRevision!==journal.graph.revision)return reply({},409)
      journal.sections[1].events.push({...body,id:92,changedAt:'2026-01-01T10:00:00Z'})
      journal.graph.revision++
      occurrences[1].entryCount++
      return reply({journal,canEdit:true,canManage:true})
    }
    if(p==='/sessions/table/graph-nodes/status'&&req.method==='PATCH'){
      const rows={chapters:graph.chapters,scenes:scenes.scenes}[body.level]
      for(const row of rows.filter(r=>body.ids.includes(r.id)))row.status=body.status
      return reply({},204)
    }
    if(p==='/sessions/table/graph-nodes/positions'&&req.method==='PATCH'){
      const rows={chapters:graph.chapters,scenes:scenes.scenes,blocks:blocks.items}[body.level]
      for(const point of body.positions){
        const node=rows.find(r=>r.id===point.id)
        if(!node)return reply({},404)
        const old=point.expected
        if(old&&(old.x!==(node.positionX??0)||old.y!==(node.positionY??0)||
          old.parentId!==(node.arcId??node.chapterId??node.sceneId)))return reply({},409)
      }
      for(const point of body.positions){
        const node=rows.find(r=>r.id===point.id)
        node.positionX=point.x;node.positionY=point.y
      }
      return reply({},204)
    }
    if(p==='/sessions/table/chapters')return reply({chapters:[chapter]})
    if(p==='/sessions/table/events' && req.method==='POST') {
      const initiative=body.type==='dice_roll'&&body.data?.kind==='initiative'&&!body.data.sheetInitiative&&
        (party.participants.some(p=>p.charUuid===body.actorCharUuid)||battle.data.combatants.some(row=>row.uid===body.data.npcActor?.uid))
      const effect=body.type==='dice_roll'&&['dice','saving_throw'].includes(body.data?.kind)&&
        !body.data.damageRoll&&battle.data.combatants.some(row=>row.type==='npc'&&row.uid===body.data.npcActor?.uid)
      const note=data.noteRoll && body.type==='dice_roll' && body.data?.kind==='formula' && body.actorCharUuid===data.hero.uuid
      if (!body.clientActionId || !['dice_roll','spell_used'].includes(body.type) || (!initiative&&!effect&&!note&&body.actorCharUuid!=='veiled') ||
          body.visibility!=='public')return reply({},400)
      if(body.type==='dice_roll' && !Number.isFinite(body.data?.result?.total))return reply({},400)
      if(body.type==='spell_used' && (!body.data?.savingThrow || body.data?.result))return reply({},400)
      if(!formulaEvents.has(body.clientActionId))formulaEvents.set(body.clientActionId,
        {...body,id:985+formulaEvents.size,authorUserId:7})
      return reply({event:formulaEvents.get(body.clientActionId)},201)
    }
    if(p==='/sessions/table/events')return reply({events:recordSheetEvents?chronicle:Array.from(formulaEvents.values())})
    if(p==='/maps/library/preview'&&thumbnail){
      res.writeHead(200,{'Content-Type':'image/png','Cache-Control':'no-store'})
      return res.end(thumbnail)
    }
    if(p==='/maps'){
      const scope=url.searchParams.get('scope')
      return reply(scope==='catalogue'?[publication,...(map.publishedAt?[map]:[])]:
        scope==='subscriptions'?(publication.subscribed?[publication]:[]):[map,...copies])
    }
    if(p==='/maps/catalogue')return reply(publication)
    if(p==='/maps/subscriptions/catalogue'&&['PUT','DELETE'].includes(req.method)){
      publication.subscribed=req.method==='PUT'
      return reply(publication)
    }
    if(p==='/maps/ratings/catalogue'&&['PUT','DELETE'].includes(req.method)){
      const score=req.method==='PUT'?body.rating:0
      if(!Number.isInteger(score)||score<0||score>5)return reply({},400)
      publication.myRating=score
      publication.ratingCount=score?3:2
      publication.rating=(9+score)/publication.ratingCount
      return reply(publication)
    }
    if(p==='/maps/library/publish'&&req.method==='POST'){
      if(!map.publishedAt){
        if(body.revision!==map.revision)return reply({},409)
        map.publishedAt='2026-12-28'
        map.revision++
      }
      return reply(map)
    }
    if(p==='/maps/catalogue/copy'||p==='/maps/library/copy'){
      const src=p.includes('catalogue')?publication:map
      if(!src.owned&&!src.subscribed)return reply({},403)
      const copy={...structuredClone(src),id:'private-'+(copies.length+1),name:src.name+' · копия',
        owned:true,subscribed:false,publishedAt:null,revision:1,rating:0,ratingCount:0,myRating:0}
      copies.push(copy)
      return reply(copy)
    }
    const own=copies.find(row=>p==='/maps/'+row.id)
    if(own)return reply(own)
    if(p==='/public/sessions/DEMO/map' && mapDisplay.revision>1 && !mapDisplay.visible)return reply({display:mapDisplay,map:null})
    if(p==='/public/sessions/DEMO/map')return reply({display:mapDisplay.visible?mapDisplay:{visible:true},map:{...map,id:mapDisplay.mapId||map.id,owned:false,
      document:{...map.document,zones:[{id:'room',cells:[],rects:[{x:2,y:1,width:5,height:7}]}]},
      state:{fog:true,defaultVisibility:'hidden',zones:{room:'visible'},objects:{},tokens:[{x:4.5,y:5.5,color:'#48dd87',size:1}]}}})
    if(p==='/maps/materials')return reply({...map,id:'materials',name:'Текстуры',document:{...map.document,
      width:10,height:6,tiles:[],grid:{visible:false},objects:textures.map(({id},index)=>({
        id:'box'+index,kind:'crate',modelId:id,x:3+index*4,y:3,scale:3.5,rotation:0}))}})
    for (const t of textures) if (p==='/maps/models/'+t.id+'/lod'&&url.searchParams.get('sha')===t.hash) {
      res.writeHead(200,{'Content-Type':'model/gltf-binary','Cache-Control':'no-store'})
      return res.end(t.bytes)
    }
    if(p==='/maps/models'||p==='/public/sessions/DEMO/map-models')return reply([
      {id:'arch',uuid:arch,tileType:'floor',width:1,height:1,name:'Арка',collectionName:'Зал',canStand:true,
        placementPoints:[{x:.5,y:.5,elevation:.12}],surfaceHeight:.12},
      {id:'study',uuid:box,tileType:'object',width:1,height:1,name:'Куб',maxHeight:1,
        lodUrl:'/api'+p+'/'+box+'/lod?sha='+digest,assetBytes:{lod:mesh.length}},
      ...(p==='/maps/models'?textures.map(t=>t.model):[])
    ])
    if((p==='/maps/models/'+box+'/lod'||p==='/public/sessions/DEMO/map-models/'+box+'/lod')&&url.searchParams.get('sha')===digest){
      res.writeHead(200,{'Content-Type':'model/gltf-binary','Cache-Control':'no-store'})
      return res.end(mesh)
    }
    if(p==='/maps/library' && req.method==='PATCH'){
      if(map.publishedAt)return reply({},403)
      if(body.baseVersion!==map.revision)return reply({},409)
      try { Object.assign(map,applyDocumentPatches(structuredClone(map),body.patches)) }
      catch { return reply({},400) }
      return reply({fromVersion:map.revision,version:++map.revision,mutationId:body.mutationId,patches:body.patches})
    }
    if(p==='/maps/library')return reply(map)
    if(p==='/admin-panel/stats')return reply({users:5,characters:8,templates:3,baseItems:6,userItems:0,baseSuggests:1,logs:0})
    if(p==='/music/tracks')return reply({tracks:tunes})
    if(p==='/music/albums')return reply({albums})
    if(p==='/music/tags') {
      if(req.method==='POST'){tags.push({id:8,name:body.name});return reply(tags.at(-1))}
      return reply({tags})
    }
    if(p==='/sessions/table/music'){
      if(req.method==='PUT'){
        sound={...body,syncedAt:Date.now()}
        refresh('/public/sessions/DEMO/presentation/events')
        return reply({},204)
      }
      return reply({...sound,serverTime:Date.now()})
    }
    if(p==='/public/sessions/DEMO/presentation/music')return reply({...sound,enabled:presentation.broadcastMusic,
      trackUrl:sound.trackId?playUrl(sound.trackId):null,serverTime:Date.now()})
    if(p==='/music/albums/4/order'&&req.method==='PUT'){
      const ids=tunes.filter(t=>t.albumIds.includes(4)).map(t=>t.id)
      if(!Array.isArray(body.trackIds)||ids.length!==body.trackIds.length||!ids.every(id=>body.trackIds.includes(id)))return reply({},400)
      albumOrder=body.trackIds
      return reply({},204)
    }
    if(p.startsWith('/music/albums/')&&p.endsWith('/tracks')) {
      const albumId=Number(p.split('/')[3])
      if(req.method==='POST'){
        const track=tunes.find(t=>t.id===body.trackId)
        if(albumId!==4||!track)return reply({},400)
        track.albumIds.push(albumId)
        albums[1].trackCount++
        return reply({},204)
      }
      const tracks=tunes.filter(t=>t.albumIds.includes(albumId))
      if (albumId===4&&albumOrder.length) tracks.sort((a,b)=>albumOrder.indexOf(a.id)-albumOrder.indexOf(b.id))
      return reply({tracks})
    }
    if(p.includes('/music/tracks/')&&p.endsWith('/url'))return reply({url:playUrl(p.split('/').at(-2)),ttlSec:3600})
    reply({},404)
  }
  return {handle,requests,resolveCast,timers}
}
