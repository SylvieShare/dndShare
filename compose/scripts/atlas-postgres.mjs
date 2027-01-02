import assert from 'node:assert/strict'
import {json,sessionFixture} from './postgres-session.mjs'

const [origin,hero]=process.argv.slice(2)
const {browser,requests,errors,login,shot,tap,sessions}=await sessionFixture(origin,hero,'atlas-parallel')
const room=sessions+'/64000000-0000-4000-8000-000000000010'
const endpoint=room+'/global-maps'
const mutation=endpoint+'/64000000-0000-4000-8000-000000000011'

try{
  const left=await login('guest'),right=await login('guest'),player=await login('owner')
  const read=async()=> (await json(await left.request.get(endpoint))).maps[0]
  assert.equal((await player.request.get(endpoint)).status(),403)
  const guide=await left.request.put(origin+'/api/account/tutorials',{data:{
    flowId:'session-dm',sourceKey:'source:1',device:'mobile',revision:57,status:'dismissed'}})
  assert.equal(guide.status(),204)
  const image=Buffer.from(await left.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=640
    canvas.height=480
    const ctx=canvas.getContext('2d')
    ctx.fillStyle='#29517d'
    ctx.fillRect(0,0,640,480)
    return canvas.toDataURL('image/png').split(',')[1]
  }),'base64')
  for(const page of [left,right])await page.route(origin+'/api/atlas-fixture-local.png',
    route=>route.fulfill({contentType:'image/png',body:image}))

  async function visit(page,label){
    await page.goto('about:blank')
    const loaded=page.waitForResponse(r=>r.url()===endpoint&&r.ok(),{timeout:18000})
    await page.goto(origin+'/sessions/64000000-0000-4000-8000-000000000010?view=globalMaps',
      {waitUntil:'domcontentloaded'})
    await loaded
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1400)
    await shot(page,label)
  }
  async function marker(page,point){
    for(let i=0;i<35;i++){
      const png=await page.screenshot()
      const position=await page.evaluate(async ({png,x,y})=>{
        const image=new Image()
        image.src='data:image/png;base64,'+png
        await image.decode()
        const canvas=document.createElement('canvas')
        canvas.width=image.width
        canvas.height=image.height
        const ctx=canvas.getContext('2d')
        ctx.drawImage(image,0,0)
        const pixels=ctx.getImageData(0,0,image.width,image.height).data
        let minX=image.width,minY=image.height,maxX=0,maxY=0
        for(let i=0;i<pixels.length;i+=4){
          if(pixels[i]!==41||pixels[i+1]!==81||pixels[i+2]!==125)continue
          const px=i/4%image.width,py=Math.floor(i/4/image.width)
          minX=Math.min(minX,px);maxX=Math.max(maxX,px)
          minY=Math.min(minY,py);maxY=Math.max(maxY,py)
        }
        if(maxX-minX<150||maxY-minY<100)return null
        return {x:Math.round(minX+x*(maxX-minX+1)),y:Math.round(minY+y*(maxY-minY+1))}
      },{png:png.toString('base64'),x:point.x,y:point.y})
      if(position)return position
      await page.waitForTimeout(140)
    }
    throw Error('Atlas image was not visible')
  }
  function receipt(page,status){
    return page.waitForResponse(r=>r.url()===mutation&&r.request().method()==='PATCH'&&r.status()===status,
      {timeout:14000})
  }
  function refresh(page,revision){
    return page.waitForResponse(async r=>r.url()===endpoint&&r.ok()&&(await r.json()).maps[0].revision===revision,
      {timeout:12000})
  }
  async function beginMove(page,point,dx,dy){
    const p=await marker(page,point)
    await page.mouse.move(p.x,p.y)
    await page.mouse.down()
    await page.mouse.move(p.x+dx,p.y+dy,{steps:10})
  }
  async function move(page,point,dx,dy){
    const saved=receipt(page,200)
    await beginMove(page,point,dx,dy)
    await page.mouse.up()
    const result=await saved
    await page.waitForTimeout(450)
    return result.request().postDataJSON()
  }
  const position=p=>[p.x,p.y]
  const points=map=>map.routes[0].points

  await Promise.all([visit(left,'left-initial'),visit(right,'right-initial')])
  const first=await read()
  const [port,,tower]=points(first)
  const p=await marker(left,port)
  await tap(left,p.x,p.y)
  await shot(left,'left-stop-editor')
  await tap(left,114,713)
  await left.keyboard.press('Control+A')
  await left.keyboard.press('Backspace')
  await left.waitForTimeout(140)
  await left.keyboard.insertText('У причала')

  const newForEditor=refresh(left,first.revision+1)
  await move(right,port,34,19)
  await newForEditor
  const movedPort=points(await read())[0]
  assert.notDeepEqual(position(movedPort),position(port))
  const oldNote=receipt(left,409),savedNote=receipt(left,200)
  await tap(left,322,884)
  assert.equal((await oldNote).request().postDataJSON().baseVersion,first.revision)
  assert.equal((await savedNote).request().postDataJSON().baseVersion,first.revision+1)
  const afterNote=await read()
  assert.equal(points(afterNote)[0].note,'У причала')
  assert.deepEqual(position(points(afterNote)[0]),position(movedPort))
  await shot(left,'left-note-preserved-position')

  await visit(right,'right-before-parallel')
  await beginMove(left,points(afterNote)[0],20,-30)
  const duringDrag=refresh(left,afterNote.revision+1)
  await move(right,tower,-30,-24)
  await duringDrag
  const movedTower=points(await read())[2]
  assert.notDeepEqual(position(movedTower),position(tower))
  await shot(left,'left-drag-after-live-update')
  const oldMove=receipt(left,409),savedMove=receipt(left,200)
  await left.mouse.up()
  assert.equal((await oldMove).request().postDataJSON().baseVersion,afterNote.revision)
  const sent=(await savedMove).request().postDataJSON()
  assert.equal(sent.baseVersion,afterNote.revision+1)
  const afterParallel=await read()
  assert.deepEqual(position(points(afterParallel)[0]),position(sent.patches[0].value))
  assert.deepEqual(position(points(afterParallel)[2]),position(movedTower))
  assert.equal(points(afterParallel)[0].note,'У причала')
  await shot(left,'left-parallel-preserved')

  await visit(right,'right-before-collision')
  const same=points(afterParallel)[0]
  await beginMove(left,same,-27,-29)
  const competing=refresh(left,afterParallel.revision+1)
  await move(right,same,19,33)
  await competing
  const conflictRequest=receipt(left,409)
  await left.mouse.up()
  const conflicted=(await conflictRequest).request().postDataJSON()
  assert.equal(conflicted.baseVersion,afterParallel.revision)
  await left.waitForTimeout(1300)
  await shot(left,'left-conflict')
  const writes=()=>requests.filter(line=>line.includes(' PATCH ')&&line.includes('/global-maps/')).length
  const beforeReview=writes()
  await visit(left,'left-restored-conflict')
  const competingMap=await read()
  assert.equal(competingMap.revision,afterParallel.revision+1)
  assert.equal(writes(),beforeReview)
  await tap(left,182,606)
  await shot(left,'left-apply-coordinates')
  assert.equal(writes(),beforeReview)
  const resolved=receipt(left,200)
  await tap(left,321,884)
  const packet=(await resolved).request().postDataJSON()
  assert.equal(packet.baseVersion,competingMap.revision)
  assert.notEqual(packet.mutationId,conflicted.mutationId)
  assert.equal(packet.patches.length,1)
  const final=await read()
  assert.equal(final.revision,first.revision+6)
  assert.deepEqual(position(points(final)[0]),position(conflicted.patches[0].value))
  assert.equal(points(final)[0].note,'У причала')
  assert.deepEqual(points(final).slice(1),points(afterParallel).slice(1))
  assert.deepEqual(packet.patches[0].value,points(final)[0])
  await Promise.all([visit(left,'left-reopened'),visit(right,'right-reopened')])
  assert.deepEqual(await read(),final)
  assert.equal(writes(),beforeReview+1)
  assert.deepEqual(errors,Array(3).fill('guest 409 '+new URL(mutation).pathname))
  console.log('Verified concurrent note and geometry edits, live drag, restored conflict and reviewed coordinate pair')
} catch(error){
  console.error(requests.slice(-18),errors)
  throw error
} finally{
  await browser.close()
}
