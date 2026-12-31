import fs from 'node:fs'
import path from 'node:path'
import {createHash} from 'node:crypto'

export function sha256(bytes){
  return createHash('sha256').update(bytes).digest('hex')
}

// Identify the actual bundles being served. A git revision alone doesn't tell
// which frozen Vue release or development Wasm directory was used.
export function bundleId(directory){
  const hash=createHash('sha256')
  const visit=dir=>{
    for(const entry of fs.readdirSync(dir,{withFileTypes:true}).sort((a,b)=>a.name<b.name?-1:a.name>b.name?1:0)){
      const file=path.join(dir,entry.name)
      if(entry.isDirectory())visit(file)
      else if(entry.isFile()){
        const name=path.relative(directory,file).split(path.sep).join('/')
        hash.update(JSON.stringify([name,sha256(fs.readFileSync(file))]))
      }else throw Error('Unsupported bundle entry '+file)
    }
  }
  visit(directory)
  return hash.digest('hex')
}

const digest=/^[a-f0-9]{64}$/
export function loadCaptures(files,scenes,gallery=false){
  const shots=new Map()
  const images=[]
  const bundles=[null,null]
  for(const name of files){
    const rows=JSON.parse(fs.readFileSync(name,'utf8'))
    if(!Array.isArray(rows)||!rows.length)throw Error('Empty capture set '+name)
    const run=new Set()
    for(const row of rows){
      const {key,width,height,scale,client,file,warnings,bundle,imageHash}=row
      if(!scenes.includes(key)||![0,1].includes(client)||!Number.isInteger(width)||width<=0||
        !Number.isInteger(height)||height<=0||!Number.isFinite(scale)||scale<=0||
        !Array.isArray(warnings)||!warnings.every(w=>typeof w==='string'))throw Error('Unexpected capture '+key)
      const id=[key,width,client].join('/')
      if(shots.has(id))throw Error('Duplicate capture '+id)
      if(file!==['vue','compose'][client]+'-'+key+'-'+width+'.png')throw Error('Unexpected image name '+id)
      const bytes=fs.readFileSync(path.join(path.dirname(name),file))
      if(bytes.length<45||bytes.toString('hex',0,8)!=='89504e470d0a1a0a'||bytes.toString('ascii',12,16)!=='IHDR'||
        bytes.readUInt32BE(16)!==width||bytes.readUInt32BE(20)!==height||
        bytes.toString('hex',bytes.length-12)!=='0000000049454e44ae426082')throw Error('Invalid PNG or dimensions '+id)
      if(imageHash!=null && imageHash!==sha256(bytes))throw Error('Image changed '+id)
      if(bundle!=null){
        if(typeof bundle!=='string'||!digest.test(bundle))throw Error('Invalid bundle '+id)
        if(bundles[client] && bundles[client]!==bundle)throw Error('Mixed bundles '+id)
        bundles[client]=bundle
      }
      const issues=[...warnings]
      if(!bundle||!imageHash)issues.push('Архивный снимок без отпечатка сборки или изображения')
      const shot={key,width,height,scale,client,warnings:issues}
      shots.set(id,shot)
      run.add(id)
      if(gallery)images.push({...row,warnings:issues,image:bytes.toString('base64')})
    }
    for(const id of run){
      const {key,width,height,scale,client}=shots.get(id)
      const other=[key,width,1-client].join('/')
      if(!run.has(other))throw Error('Missing matching capture '+id)
      if(shots.get(other).height!==height||shots.get(other).scale!==scale)throw Error('Mismatched viewport '+id)
    }
  }
  return {captures:[...shots.values()],images,bundles}
}
