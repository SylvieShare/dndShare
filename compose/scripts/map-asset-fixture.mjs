import {createHash} from 'node:crypto'
import {readFileSync} from 'node:fs'
import {fixtureApi} from './fixture-api.mjs'

const changing='00000000-0000-0000-0000-000000000024'
const stable='00000000-0000-0000-0000-000000000025'
const before=readFileSync(new URL('../fixtures/maps/box-meshopt.glb',import.meta.url))
const after=readFileSync(new URL('../fixtures/maps/box-pbr-basis-lz.glb',import.meta.url))
const privatePath='/api/maps/models'
const publicPath='/api/public/sessions/DEMO/map-models'
const shownDecal='/api/map-decal-images/64000000-0000-4000-8000-000000000022'
const hiddenDecal='/api/map-decal-images/64000000-0000-4000-8000-000000000023'
const decalImage=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAD0lEQVR4nGPwwwEYhpYEANwSOoFBwWk/AAAAAElFTkSuQmCC','base64')

// Synthetic versioned bytes from checked-in renderer fixtures. Never targets a real library.
export function mapAssetFixture({fogged=false,signedIn=true}={}) {
  let revision=0,failCatalogue=false,revealed=false,document
  const assetHits=[],decalHits=[]
  const decal=(id,imageUrl)=>({id:'decal-'+id,name:'Метка',category:'custom',imageUrl,
    anchor:{kind:'object',id},position:[0,.5,0],normal:[0,1,0],width:.18,height:.18,
    depth:.15,rotation:0,opacity:1,color:'#ffffff'})
  const api=fixtureApi(signedIn,{configure(data){
    document={...data.map.document,width:10,height:6,grid:{visible:false},tiles:[],lights:[],areas:[],
      objects:[
        {id:'change',kind:'crate',modelId:changing,x:3,y:3,scale:3.5,rotation:0},
        {id:'stay',kind:'crate',modelId:stable,x:7,y:3,scale:3.5,rotation:0},
      ]}
    if(fogged){
      document.zones=[{id:'room',cells:[],rects:[{x:0,y:0,width:5,height:6}]}]
      document.decals=[decal('change',shownDecal),decal('stay',hiddenDecal)]
    }
    data.map.document=document
  }})
  const render=(base,id,bytes)=>base+'/'+id+'/lod?sha='+createHash('sha256').update(bytes).digest('hex')
  const sources=base=>[
    [changing,revision?'Куб с мозаикой':'Каменный куб',revision?after:before],
    [stable,'Куб без правок',before],
  ].map(([uuid,name,bytes])=>({
    uuid,name,bytes,lodUrl:render(base,uuid,bytes),
    model:{uuid,id:uuid===changing?'change':'stay',name,tileType:'object',width:1,height:1,maxHeight:1,
      lodUrl:render(base,uuid,bytes),assetBytes:{lod:bytes.length}},
  }))
  const original=api.handle
  api.handle=(req,res)=>{
    const url=new URL(req.url,'http://127.0.0.1')
    const p=url.pathname
    function reply(data,status=200) {
      api.requests.push(req.method+' '+p.slice(4))
      res.writeHead(status,{'Content-Type':'application/json','Cache-Control':'no-store'})
      return res.end(JSON.stringify(data))
    }
    if(p==='/api/map-fixture/publish') {
      revision=1
      return reply({revision})
    }
    if(p==='/api/public/sessions/DEMO/map')return reply({
      display:{visible:true,mapId:'library'},map:{id:'library',document,
        state:{fog:fogged,defaultVisibility:revealed?'visible':'hidden',zones:fogged?{room:'visible'}:{},tokens:[],objects:{}}},
    })
    if(fogged && (p===shownDecal || p===hiddenDecal)){
      decalHits.push(p)
      api.requests.push(req.method+' '+p.slice(4))
      res.writeHead(200,{'Content-Type':'image/png','Cache-Control':'no-store'})
      return res.end(decalImage)
    }
    for(const base of [privatePath,publicPath]){
      if(p===base)return failCatalogue ? reply({},503) : reply(sources(base).map(row=>row.model))
      const asset=sources(base).find(row=>row.lodUrl===p+url.search)
      if(asset){
        assetHits.push(asset.lodUrl)
        api.requests.push(req.method+' '+p.slice(4))
        res.writeHead(200,{'Content-Type':'model/gltf-binary','Cache-Control':'no-store'})
        return res.end(asset.bytes)
      }
    }
    return original(req,res)
  }
  return {api,assetHits,decalHits,changing,stable,privatePath,publicPath,shownDecal,hiddenDecal,
    publish(){revision=1},fail(value){failCatalogue=value},
    newer:render(privatePath,changing,after),publicNewer:render(publicPath,changing,after),
    publicOriginal:render(publicPath,changing,before),restore(){revision=0},reveal(){revealed=true}}
}
