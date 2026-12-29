import {createsCharacter,creationResponse} from './wizard-requests.mjs'
import assert from 'node:assert/strict'

// Two distinct opaque test swatches let us detect a fallback or swapped image in the Wasm canvas.
const portrait=[14,232,177],icon=[245,56,203]

async function upload(page,url,color,kind){
  const encoded=await page.evaluate(({color,kind})=>{
    const canvas=document.createElement('canvas')
    canvas.width=160
    canvas.height=kind==='character_portrait'?200:160
    const ctx=canvas.getContext('2d')
    ctx.fillStyle='rgb('+color.join(',')+')'
    ctx.fillRect(0,0,canvas.width,canvas.height)
    return canvas.toDataURL('image/png').split(',')[1]
  },{color,kind})
  const response=await page.request.post(url+'api/storage/images',{multipart:{
    file:{name:'image.png',mimeType:'image/png',buffer:Buffer.from(encoded,'base64')},
    ...(kind==='character_icon'?{purpose:kind}:{})}})
  assert.ok(response.ok())
  return response.json()
}

async function visible(page,name,colors){
  const pixels=await page.evaluate(async ({data,colors})=>{
    const image=new Image()
    image.src='data:image/png;base64,'+data
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const ctx=canvas.getContext('2d')
    ctx.drawImage(image,0,0)
    const rgba=ctx.getImageData(0,0,image.width,image.height).data
    return colors.map(([r,g,b])=>{
      let n=0
      for(let i=0;i<rgba.length;i+=4){
        if(Math.abs(rgba[i]-r)<4 && Math.abs(rgba[i+1]-g)<4 && Math.abs(rgba[i+2]-b)<4)n++
      }
      return n
    })
  },{data:(await page.screenshot()).toString('base64'),colors})
  console.log(name,pixels)
  for(const count of pixels)assert.ok(count>300,name+' expected image, got '+count+' pixels')
}

export async function wizardMediaSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const face=await upload(page,url,portrait,'character_portrait')
  const rejected=process.argv.includes('--wizard-rejected-icon')
  const badge=await upload(page,url,icon,rejected?'untyped':'character_icon')
  const legacy='dnd-create-wizard-v2'
  const source=JSON.stringify({version:'2014',flowVersion:4,name:'Руна',step:5,
    race:{id:50},charClass:{id:51},background:{id:52},
    persona:{portrait:{upload_id:face.upload_id,url:'/stale-portrait.webp'},
      icon:{upload_id:badge.upload_id,url:'/stale-icon.webp'}}})
  await page.evaluate(({legacy,source})=>localStorage.setItem(legacy,source),{legacy,source})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(600)}
  const start=requests.length
  await page.goto(url+'#/chars/new?system=dnd5e')
  await capture('media-offer',1800)
  await tap(196,172)
  await capture('media-confirm',450)
  await tap(279,558)
  await capture('media-wizard',1600)
  await visible(page,'wizard',[portrait,icon])
  if(rejected){
    const read=()=>page.evaluate(async()=>JSON.parse(await window.readWrite('dndshare-compose','account:7:wizard:1')))
    const draft=await read()
    for(const cancel of [true,false]){
      await tap(286,35)
      const result=page.waitForResponse(creationResponse,{timeout:10000})
      await tap(286,508)
      const failure=await result
      assert.equal(failure.status(),400)
      assert.equal(failure.request().postDataJSON().iconImageUploadId,badge.upload_id)
      await capture('media-rejected')
      assert.deepEqual(await read(),draft)
      if(cancel){
        await tap(180,530)
        await capture('media-declined')
        assert.deepEqual(await read(),draft)
      }else{
        await tap(280,530)
        await capture('media-removed')
        const updated=await read()
        assert.deepEqual(updated,{...draft,iconUploadId:null})
      }
    }
    assert.equal(requests.slice(start).filter(createsCharacter).length,2)
  }
  await tap(286,35)
  await capture('media-partial')
  const result=page.waitForResponse(creationResponse,{timeout:10000})
  await tap(286,508)
  const response=await result
  assert.ok(response.ok())
  const body=response.request().postDataJSON()
  assert.equal(body.iconImageUploadId,rejected?undefined:badge.upload_id)
  assert.equal(body.data.values.ava.upload_id,face.upload_id)
  const {uuid}=await response.json()
  const sheet=url+'#/char/'+uuid
  await page.waitForURL(sheet,{timeout:10000})
  await capture('media-created',1500)
  if(!rejected)await visible(page,'sheet',[icon])
  await page.goto(sheet+'?tab=personality')
  await page.reload()
  await page.waitForSelector('canvas')
  await capture('media-reopened',2600)
  await visible(page,'personality',rejected?[portrait]:[portrait,icon])
  await page.goto(url+'#/chars')
  await capture('media-list',1800)
  if(!rejected)await visible(page,'characters',[icon])
  assert.equal(await page.evaluate(key=>localStorage.getItem(key),legacy),source)
  const list=await (await page.request.get(url+'api/chars')).json()
  assert.equal(list.chars.filter(c=>c.data.values.name==='Руна').length,1)
  const writes=requests.slice(start).filter(row=>!row.startsWith('GET '))
  assert.equal(writes.length,rejected?3:1)
  assert.ok(writes.every(row=>row.startsWith('PUT /chars/creation/')))
}
