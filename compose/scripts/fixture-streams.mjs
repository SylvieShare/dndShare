// Handle event streams and binary bodies before the JSON request reader.
// The upload index is shared with the session and presentation endpoints.
export function fixtureStreams({tunes,items,hero,uploads,user}) {
  const creationIcons=new Map()
  let nextUploadId=101
  const decalImages=[]
  const sealId='11111111-2222-4333-8444-555555555555'
  let decalPng
  const feeds=new Map()
  function refresh(path) {
    for(const res of feeds.get(path)||[])res.write('data: refresh\n\n')
  }
  async function handle(p,req,res,signedIn,reply) {
    if(['/sessions/table/map-events','/sessions/table/global-map-events','/public/sessions/DEMO/map-events',
        '/public/sessions/FLAT/map-events','/public/sessions/DEMO/presentation/events','/public/sessions/SHOW/presentation/events'].includes(p)){
      res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-store'})
      if(!feeds.has(p))feeds.set(p,new Set())
      feeds.get(p).add(res)
      res.write(p.endsWith('map-events')?'retry: 3000\ndata: refresh\n\n':'retry: 3000\n\n')
      res.on('close',()=>feeds.get(p)?.delete(res))
      return
    }
    if(signedIn && p==='/storage/videos' && req.method==='POST') {
      const blocks=[]
      for await(const b of req)blocks.push(b)
      const binary=Buffer.concat(blocks)
      if(!binary.includes('video/webm') || !binary.includes(Buffer.from([26,69,223,163])))return reply({},400)
      return reply({upload_id:1071,url:'https://storage.yandexcloud.net/dndshare/fixtures/clip.webm'})
    }
    if(signedIn && p==='/music/tracks' && req.method==='POST') {
      const blocks=[]
      for await(const b of req)blocks.push(b)
      const binary=Buffer.concat(blocks)
      if(!binary.includes('audio/wav')||!binary.includes('RIFF'))return reply({},400)
      tunes.push({id:13,name:'Проба звука',isSystem:false,albumIds:[],tags:[],durationSec:45})
      return reply(tunes.at(-1))
    }
    if(p==='/maps/decals' && signedIn){
      if(req.method==='GET')return reply(decalImages)
      if(req.method==='POST'){
        const chunks=[]
        for await(const part of req)chunks.push(part)
        const bytes=Buffer.concat(chunks)
        const form=bytes.toString('latin1')
        const name=form.match(/name="name"\r\n\r\n([^\r\n]+)/)?.[1]
        const start=bytes.indexOf(Buffer.from([137,80,78,71,13,10,26,10]))
        const end=bytes.indexOf('IEND',start)
        if(start<0 || end<start || !name || !form.includes('name="category"\r\n\r\ncustom'))return reply({},400)
        decalPng=bytes.subarray(start,end+8)
        const image={name:Buffer.from(name,'latin1').toString('utf8'),category:'custom',id:sealId,
          imageUrl:'/api/map-decal-images/'+sealId,pixelWidth:decalPng.readUInt32BE(16),pixelHeight:decalPng.readUInt32BE(20)}
        decalImages.push(image)
        return reply(image,201)
      }
    }
    if(p==='/map-decal-images/'+sealId && decalPng){
      res.writeHead(200,{'Content-Type':'image/png'})
      return res.end(decalPng)
    }
    const itemSlot = p.startsWith('/items/117/') ? p.split('/').pop().split('-')[0] : ''
    const heroIcon = p==='/char/hero/icon-image'
    const art = heroIcon ? hero : ['cover','icon'].includes(itemSlot) && items.find(r=>r.id===117)
    const field = (itemSlot || 'icon') + 'ImageUrl'
    if(signedIn && art && itemSlot && ['POST','DELETE'].includes(req.method)){
      const versions=new URL(req.url,'http://127.0.0.1').searchParams.getAll('expectedVersion')
      if(versions.length!==1 || versions[0]!==art.changedAt)return reply({desc:'stale image version'},409)
    }
    function advanceArtwork(){
      if(heroIcon)hero.version++
      else art.changedAt=new Date(Date.parse(art.changedAt)+1000).toISOString()
    }
    if(signedIn && art && req.method==='DELETE' && (heroIcon || p==='/items/117/'+itemSlot)) {
      art[field]=null
      advanceArtwork()
      return reply({},heroIcon?200:204)
    }
    if(signedIn && (p==='/storage/images' || art && p.endsWith('-image')) && req.method==='POST') {
      const blocks=[]
      for await(const b of req)blocks.push(b)
      const binary=Buffer.concat(blocks)
      const offset=binary.indexOf(Buffer.from([137,80,78,71,13,10,26,10]))
      const end=binary.indexOf(Buffer.from([73,69,78,68,174,66,96,130]),offset)
      if(offset<0 || end<offset+24)return reply({},400)
      const image=binary.subarray(offset,end+8)
      // Both Vue and Compose Web append purpose after the PNG, Android before it.
      const purpose='name="purpose"\r\n\r\ncharacter_icon\r\n'
      const icon=binary.subarray(0,offset).includes(purpose)||binary.subarray(end+8).includes(purpose)
      const width=image.readUInt32BE(16),height=image.readUInt32BE(20)
      if((icon||heroIcon) && (width!==height||width>256))return reply({},400)
      while(uploads.has(nextUploadId))nextUploadId++
      const id=nextUploadId++
      uploads.set(id,image)
      if(icon && !art)creationIcons.set(id,user.id)
      if(art){
        art[field]='/api/storage/images/'+id
        advanceArtwork()
        return reply({[field]:art[field],[(itemSlot || 'icon')+'ImageId']:id})
      }
      return reply({upload_id:id,url:'/api/storage/images/'+id,width,height})
    }
    if(signedIn && p.startsWith('/storage/images/') && req.method==='GET'){
      const image=uploads.get(Number(p.split('/').pop()))
      if(!image)return reply({},404)
      res.writeHead(200,{'Content-Type':'image/png','Cache-Control':'no-store'})
      return res.end(image)
    }
    return false
  }
  return {handle,refresh,creationIcons}
}
