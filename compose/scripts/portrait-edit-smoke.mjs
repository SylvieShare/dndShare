import assert from 'node:assert/strict'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'
import {waitForPrimaryAction} from './canvas-actions.mjs'

// Use a synthetic asymmetric image so an unexpected reset to the centre is detectable.
export async function portraitEditSmoke(page,url,snapshot,requests){
  const engine=page.context().browser().browserType().name()
  const capture=(label,delay)=>snapshot(engine+'-'+label,delay)
  console.log('Sheet portrait and formatted text',engine)
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const actor=url+'api/char/hero'
  const read=async()=> (await (await page.request.get(actor)).json()).data.values
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:50});await page.waitForTimeout(600)}
  async function resize(width){
    await page.setViewportSize({width,height:915})
    await page.waitForTimeout(950)
  }
  await resize(390)
  await page.goto(url+'#/char/hero?tab=personality')
  const ready=page.waitForResponse(r=>r.url()===actor && r.ok())
  await page.reload()
  await ready
  await page.waitForSelector('canvas')
  await capture('portrait-start',1700)
  const before=await read()
  const writes=()=>requests.filter(r=>r==='PATCH /char/hero/data'||r==='POST /storage/images')
  async function persisted(response){
    await waitForSavedSheet(page,7,'hero',(await response.json()).version,0)
  }
  if(process.argv.includes('--appearance-edit'))return appearance(before)
  page.on('request',req=>{
    if(req.url()===actor+'/data' && req.method()==='PATCH'){
      const {mutationId,baseVersion,patches}=req.postDataJSON()
      console.log('Sheet edit',mutationId,baseVersion,patches.map(p=>p.path))
    }
  })
  const file=await page.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=1200
    canvas.height=800
    const ctx=canvas.getContext('2d')
    for(const [x,color] of [[0,'#e83840'],[400,'#36c070'],[800,'#4573d4']]){
      ctx.fillStyle=color
      ctx.fillRect(x,0,400,800)
    }
    return canvas.toDataURL('image/png').split(',')[1]
  })
  const input={name:'Портрет.png',mimeType:'image/png',buffer:Buffer.from(file,'base64')}
  await tap(72,414)
  await capture('portrait-menu')
  async function pick(){
    if(engine==='firefox'){
      // Playwright's Firefox dispatches cancel immediately before setFiles,
      // including on a bare file input. Stub only this next picker. Keep
      // the application's decoding, cropping and upload path intact.
      await page.evaluate(base64=>{
        const proto=HTMLInputElement.prototype
        const original=proto.click
        const own=Object.getOwnPropertyDescriptor(proto,'click')
        proto.click=function(){
          if(this.type!=='file')return original.call(this)
          if(own)Object.defineProperty(proto,'click',own)
          else delete proto.click
          const transfer=new DataTransfer()
          transfer.items.add(new File([Uint8Array.from(atob(base64),c=>c.charCodeAt(0))],
            'Портрет.png',{type:'image/png'}))
          this.files=transfer.files
          this.dispatchEvent(new Event('input',{bubbles:true}))
          this.dispatchEvent(new Event('change',{bubbles:true}))
        }
      },file)
      await page.mouse.click(138,811,{delay:50})
    }else{
      const picking=page.waitForEvent('filechooser',{timeout:5000})
      await page.mouse.click(138,811,{delay:50})
      await (await picking).setFiles(input)
    }
    await capture('portrait-loaded',1200)
    await waitForPrimaryAction(page,280,708)
    await tap(113,637)
    await page.mouse.move(308,420)
    await page.mouse.down()
    await page.mouse.move(75,420,{steps:20})
    await page.mouse.up()
    await page.waitForTimeout(400)
  }
  async function checkBands(width){
    const sample=await page.screenshot({clip:{x:width/2-110,y:375,width:220,height:8}})
    const bands=await page.evaluate(async data=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
      canvas.width=image.width
      canvas.height=image.height
      ctx.drawImage(image,0,0)
      const row=ctx.getImageData(0,0,image.width,1).data
      const result=[]
      for(let x=0;x<row.length;x+=4){
        const [r,g,b]=row.subarray(x,x+3)
        if(g>r+60&&g>b+45)result.push('G')
        else if(b>r+60&&b>g+55)result.push('B')
        else result.push('?')
      }
      return result.join('')
    },sample.toString('base64'))
    assert.match(bands,/^G{35,90}\?{0,3}B{129,185}$/,width+' crop '+bands)
  }
  await pick()
  await capture('portrait-offset')
  await tap(183,706)
  await capture('portrait-cancel')
  assert.deepEqual(writes(),[])
  assert.deepEqual(await read(),before)
  await pick()
  for(const w of [834,1440,390]){
    await resize(w)
    await capture('portrait-crop-'+w,150)
    await checkBands(w)
  }
  assert.deepEqual(writes(),[])
  const interrupted=process.argv.includes('--portrait-interrupted')
  const history=async()=> (await (await page.request.get(actor+'/history')).json()).changes
  const baseline=await history()
  const packets=[]
  const dropped=Promise.withResolvers()
  if(interrupted)await page.route(actor+'/data',async route=>{
    const packet=route.request().postDataJSON()
    packets.push(packet)
    if(packets.length>1)return route.continue()
    try{
      const response=await route.fetch()
      assert.ok(response.ok())
      const accepted=await response.json()
      await route.abort('failed')
      dropped.resolve(accepted)
    }catch(error){dropped.reject(error)}
  })
  const sent=page.waitForResponse(r=>r.url()===url+'api/storage/images'&&r.request().method()==='POST',{timeout:8000})
  const patched=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:24000})
  const uploaded=sent.then(async response=>{assert.ok(response.ok());return response.json()})
  const [info,change]=await Promise.all([uploaded,patched,(async()=>{
    await tap(276,713)
    if(interrupted){
      await uploaded
      const accepted=await dropped.promise
      assert.equal(accepted.mutationId,packets[0].mutationId)
      await page.reload()
      await page.waitForSelector('canvas')
    }
  })()])
  assert.ok(change.ok())
  console.log('Uploaded',info)
  assert.equal(info.width,Math.round(info.height*.8))
  assert.ok(info.height<500 && info.height>300,'Unexpected zoom level')
  assert.deepEqual(change.request().postDataJSON().patches.map(p=>p.path),[['values','ava']])
  await persisted(change)
  const after=await read()
  assert.equal(after.ava.upload_id,info.upload_id)
  assert.equal(info.url,'/api/storage/images/'+info.upload_id)
  const pixels=await page.evaluate(async path=>{
    const image=new Image()
    image.src=path
    await image.decode()
    const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
    canvas.width=image.width
    canvas.height=image.height
    ctx.drawImage(image,0,0)
    return [.12,.52,.9].map(x=>Array.from(ctx.getImageData(image.width*x,image.height/2,1,1).data))
  },info.url)
  assert.deepEqual(pixels,[[54,192,112,255],[69,115,212,255],[69,115,212,255]])
  assert.deepEqual({...after,ava:null},{...before,ava:null})
  // A dropped reply already triggered a reload while the patch was in flight.
  // Keep the new page alive until the recovered sheet has rendered.
  if(!interrupted||process.argv.includes('--portrait-double-reload'))await page.reload()
  await page.waitForSelector('canvas')
  await capture('portrait-persisted',1600)
  assert.deepEqual(await read(),after)
  const edits=await history()
  assert.equal(edits.length,baseline.length+1)
  assert.equal(edits[0].mutationId,change.request().postDataJSON().mutationId)
  if(interrupted){
    assert.ok(packets.length>=2)
    for(const packet of packets)assert.deepEqual(packet,packets[0])
    assert.equal(writes().filter(row=>row.startsWith('POST')).length,1)
    console.log('Recovered portrait with one history entry',edits[0].mutationId)
    return
  }
  assert.deepEqual(writes(),['POST /storage/images','PATCH /char/hero/data'])
  await tap(72,414)
  await capture('portrait-after-menu')
  await tap(207,813)
  await capture('portrait-recrop')
  await checkBands(390)
  await tap(182,711)
  assert.deepEqual(await read(),after)
  const removed=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:8500})
  await tap(321,812)
  const result=await removed
  assert.ok(result.ok())
  await persisted(result)
  const changes=result.request().postDataJSON().patches
  assert.deepEqual(changes.map(p=>p.path),[['values','ava']])
  assert.equal(changes[0].value,null)
  assert.deepEqual(await read(),{...before,ava:null})
  assert.deepEqual(writes(),['POST /storage/images','PATCH /char/hero/data','PATCH /char/hero/data'])
  await appearance({...before,ava:null})

  async function appearance(original){
    const previous=writes()
    await tap(190,404)
    await capture('portrait-rich')
    await tap(188,553)
    await page.keyboard.insertText('Шрам')
    await page.waitForTimeout(500)
    await page.keyboard.press('Control+a')
    await capture('appearance-selection',430)
    await tap(147,427)
    await capture('appearance-bold',300)
    await tap(340,385)
    async function replace(text){
      await tap(110,743)
      await page.keyboard.press('Control+a')
      await page.waitForTimeout(300)
      await page.keyboard.insertText(text)
      await page.waitForTimeout(380)
    }
    await replace('Не сохранять')
    await tap(226,883)
    await capture('appearance-cancel')
    await tap(251,479)
    await capture('appearance-restored')
    assert.deepEqual(await read(),original)
    await tap(340,385)
    await tap(244,741)
    await page.keyboard.insertText(' на щеке')
    await capture('appearance-panel')
    for(const w of [834,1440,390]){
      await resize(w)
      await capture('appearance-panel-'+w,200)
    }
    assert.deepEqual(await read(),original)
    await tap(316,881)
    await capture('appearance-inline')
    assert.deepEqual(await read(),original)
    const saved=page.waitForResponse(r=>r.url()===actor+'/data'&&r.request().method()==='PATCH',{timeout:8500})
    await tap(319,655)
    const reply=await saved
    assert.ok(reply.ok())
    await persisted(reply)
    const patches=reply.request().postDataJSON().patches
    console.log('Appearance',patches)
    assert.deepEqual(patches.map(p=>p.path),[['values','person_appearance']])
    const text=patches[0].value
    assert.equal(text.replace(/<[^>]+>/g,''),'Шрам на щеке')
    assert.equal(text,'<p><strong>Шрам на щеке</strong></p>')
    await page.reload()
    await page.waitForSelector('canvas')
    await capture('appearance-saved',1600)
    assert.deepEqual(await read(),{...original,person_appearance:text})
    assert.deepEqual(writes(),[...previous,'PATCH /char/hero/data'])
  }
}
