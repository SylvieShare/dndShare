import assert from 'node:assert/strict'
import {waitForSavedSheet} from './profile-boundary-smoke.mjs'
import {json} from './postgres-session.mjs'

// Wait for the editable origin field, including its pencil. The rendered
// loading placeholders also have a canvas and the correct selected tab.
export async function waitForOrigin(page,offset=0){
  for(let i=0;i<60;i++){
    const clip={x:170,y:256+offset,width:21,height:20}
    const png=await page.screenshot({clip})
    const ready=await page.evaluate(async data=>{
      const icon=new Image()
      icon.src='data:image/png;base64,'+data
      await icon.decode()
      const ctx=document.createElement('canvas').getContext('2d')
      ctx.drawImage(icon,0,0)
      const pixels=ctx.getImageData(0,0,icon.width,icon.height).data
      let ink=0
      for(let j=0;j<pixels.length;j+=4)if(pixels[j+2]>95)ink++
      return ink>12
    },png.toString('base64'))
    if(ready)return
    await page.waitForTimeout(140)
  }
  throw Error('Character origin editor did not appear')
}

export async function offlineOriginEdit(page,{actor,hero,owner,version,value,shot,
  cutNetwork=offline=>page.context().setOffline(offline)}){
  const context=page.context()
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:60});await page.waitForTimeout(620)}
  let sync
  await cutNetwork(true)
  try {
    await tap(96,275)
    await tap(96,810)
    await page.keyboard.press('Control+KeyA')
    await page.keyboard.insertText(value)
    await shot('offline-editor')
    await tap(318,886)
    await page.waitForTimeout(1400)
    await waitForSavedSheet(page,owner,hero,version,1)
    await shot('offline-change')
    const field=y=>page.screenshot({clip:{x:28,y,width:149,height:24}})
    const edited=await field(280)
    await page.reload()
    await page.waitForSelector('canvas',{timeout:15000})
    await page.waitForTimeout(2100)
    await waitForOrigin(page,48)
    await shot('offline-reload')
    assert.ok(edited.equals(await field(328)),'Offline reload changed the displayed character field')
    sync=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===actor+'/data'&&r.ok(),{timeout:18000})
  }finally{
    await cutNetwork(false)
  }
  await page.reload()
  const sent=(await sync).request().postDataJSON()
  assert.equal(sent.baseVersion,version)
  assert.deepEqual(sent.patches.map(p=>[p.path,p.value]),[[['values','person_origin'],value]])
  await waitForSavedSheet(page,owner,hero,version+1,0)
  await shot('synchronized')
  const final=await json(await context.request.get(actor))
  assert.equal(final.data.values.person_origin,value)
  assert.equal(final.version,version+1)
  return final
}
