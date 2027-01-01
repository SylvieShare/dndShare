import assert from 'node:assert/strict'
import path from 'node:path'
import {waitForCanvasLabel} from './canvas-actions.mjs'

export async function masterPair(page,url,capture,output,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const red=process.argv.includes('--master-red')
  const vampire=process.argv.includes('--master-v20')
  const prefix=red?'gm-red':vampire?'gm-v20':'gm-dnd'
  const viewport={width:390,height:915}
  const owner=await page.context().browser().newContext({viewport,locale:'ru-RU',extraHTTPHeaders:{'x-test-role':'player'}})
  const player=await owner.newPage()
  const errors=[]
  const ownerRequests=[],gmRequests=[]
  player.on('request',r=>ownerRequests.push(r.url()))
  page.on('request',r=>gmRequests.push(r.url()))
  player.on('pageerror',error=>errors.push(error.message))
  const base=url+'api/char/hero'
  const room=url+'api/sessions/table'
  const tap=async(target,x,y)=>{await target.mouse.click(x,y,{delay:40});await target.waitForTimeout(600)}
  const shot=async label=>capture(prefix+'-'+label,500)
  const open=async(target,gm)=>{
    const tab=red?'personality':vampire?'base':'journal'
    await target.goto('about:blank')
    const ready=target.waitForResponse(r=>r.url()===base&&r.ok(),{timeout:12000})
    const stream=gm?target.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:15000}):null
    await target.goto(url+'#/char/hero?tab='+tab+(gm?'&session=table':''))
    await Promise.all([ready,stream])
    await target.waitForTimeout(2200)
  }
  try{
    await page.setViewportSize(viewport)
    if (red && process.argv.includes('--master-red-health')) {
      const expected=url+'#/char/hero?tab=health&session=table'
      const loaded=page.waitForResponse(r=>r.url().startsWith(room+'/live')&&r.ok(),{timeout:15000})
      await page.goto(expected)
      await loaded
      await page.waitForSelector('canvas')
      await waitForCanvasLabel(page,{x:58,y:363,width:95,height:32})
      await shot('health-shortcut')
      assert.equal(page.url(),expected)
      const title=()=>page.screenshot({clip:{x:58,y:363,width:95,height:32}})
      const openTitle=await title()
      await tap(page,184,531)
      assert.ok(!openTitle.equals(await title()),'RED health editor did not dismiss')
      assert.ok(!requests.some(request=>/^(PATCH|POST|DELETE) \/char\//.test(request)))
      return
    }
    await Promise.all([open(page,true),open(player,false)])
    const original=await (await player.request.get(base)).json()
    assert.equal(original.templateName,red?'CYBERPUNK_RED':vampire?'VTM20':'DND5')
    await shot('sheet')
    await player.screenshot({path:path.join(output,prefix+'-owner.png')})
    const inbox=address=>address.startsWith(base+'/interactions?sessionUuid=table')
    assert.ok(ownerRequests.some(inbox),'Owner did not subscribe to the party inbox')
    assert.ok(!gmRequests.some(inbox),'GM must not open another player’s inbox')
    const details=player.waitForResponse(r=>r.url()===room && r.ok(),{timeout:10000})
    await tap(player,red||vampire?285:302,40)
    const view=await (await details).json()
    assert.equal(view.myCharUuid,'hero')
    assert.equal(view.myRole,'player')
    await player.screenshot({path:path.join(output,prefix+'-party.png')})
    assert.equal(ownerRequests.filter(value=>value.startsWith(room+'/live')).length,1)
    await player.keyboard.press('Escape')
    await player.waitForTimeout(600)
    const value=doc=>red?doc.data.values.identity.handle:vampire?doc.data.values.char_name:doc.data.values.notes
    const name=doc=>value(doc).replace(/<[^>]+>/g,'')
    const stored=async(target,id)=>target.evaluate(async id=>{
      const read=req=>new Promise((resolve,reject)=>{
        req.onsuccess=()=>resolve(req.result)
        req.onerror=()=>reject(req.error)
      })
      const db=await read(indexedDB.open('dndshare-compose'))
      try{
        const records=db.transaction('records','readonly').objectStore('records')
        const keys=['sheet:hero','pending','red-roll:hero','red-requests','d20-roll:hero']
        return await Promise.all(keys.map(key=>read(records.get('account:'+id+':'+key))))
      }finally{db.close()}
    },id)
    const isolated=async()=>{
      const [copy,queue,redCommand,redQueue,roll]=await stored(page,7)
      for(const row of [copy,redCommand,roll])assert.equal(row??null,null,'Foreign data in private storage')
      for(const row of [queue,redQueue])assert.ok(!JSON.parse(row??'[]').includes('hero'))
    }
    const edit=async(target,gm,text,conflict=false)=>{
      const offset=gm?36:0
      if(vampire){
        await tap(target,95,184+offset)
        await tap(target,121,448)
      }else if(red)await tap(target,103,220+offset)
      else{
        await tap(target,135,267+offset)
        await tap(target,120,385+offset)
      }
      await target.keyboard.press('Control+a')
      await target.keyboard.type(text,{delay:35})
      await target.waitForTimeout(500)
      await target.screenshot({path:path.join(output,prefix+(gm?'-edit':'-edit-player')+'.png')})
      const [answer]=await Promise.all([
        target.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===base+'/data',{timeout:9000}),
        vampire?tap(target,280,519):red?tap(target,69,281+offset):tap(target,317,490+offset),
      ])
      if(conflict){
        assert.equal(answer.status(),409)
        return
      }
      assert.ok(answer.ok())
      const updated=await (await player.request.get(base)).json()
      assert.equal(name(updated),text)
      assert.equal(answer.request().postDataJSON().baseVersion,updated.version-1)
      return updated
    }
    await isolated()
    if(process.argv.includes('--master-turns')){
      const {masterTurns}=await import('./master-turns.mjs')
      await masterTurns({page,player,url,output,room,base,original,shot,tap})
      await isolated()
      assert.deepEqual(errors,[])
      return
    }
    if(process.argv.includes('--master-vitals')){
      await page.goto(url+'#/sessions/table?view=combat')
      await page.waitForTimeout(2100)
      await shot('vitals')
      if(process.argv.includes('--master-return')){
        await tap(page,345,457)
        await shot('return-menu')
        await tap(page,92,530)
        await shot('return-health')
        const endpoint=room+'/encounter/revive'
        const packets=[]
        await page.route(endpoint,async route=>{
          packets.push(route.request().postData())
          if(packets.length===1){
            const receipt=await route.fetch()
            assert.ok(receipt.ok())
            return route.abort('failed')
          }
          return route.continue()
        })
        await tap(page,128,448)
        await page.keyboard.press('Control+a')
        await page.waitForTimeout(200)
        await page.keyboard.insertText('5')
        await shot('return-selected')
        await tap(page,281,568)
        await page.waitForTimeout(1000)
        await shot('return-pending')
        assert.equal(packets.length,1)
        const command=JSON.parse(packets[0])
        assert.equal(command.hp,5)
        assert.equal(command.characterVersion,original.version)
        assert.equal(command.turnIndex,1)
        await page.reload()
        await page.waitForTimeout(2500)
        await shot('return-reloaded')
        const [answer]=await Promise.all([
          page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===endpoint,{timeout:10000}),
          tap(page,113,262)
        ])
        assert.ok(answer.ok())
        assert.deepEqual(packets,[packets[0],packets[0]])
        const scene=await (await page.request.get(room+'/encounter')).json()
        assert.equal(scene.version,command.baseVersion+1)
        assert.equal(scene.data.turnIndex,1)
        assert.equal(scene.data.round,2)
        assert.equal(scene.data.combatants[0].position,'combat')
        assert.equal(scene.data.combatants[0].initiative,14)
        assert.equal(scene.data.combatants[0].defeatedOnScene,undefined)
        const sheet=await (await player.request.get(base)).json()
        const expected=structuredClone(original.data)
        if(red)Object.assign(expected.values.health,{current:5,dead:false,deathSavePenalty:0})
        else Object.assign(expected.values.hp,{current:5,ds_success:0,ds_failure:0})
        assert.deepEqual(sheet.data,expected)
        await shot('return-confirmed')
      }else{
        await tap(page,232,500)
        await page.waitForTimeout(1400)
        await shot('health')
        const [address,query]=new URL(page.url()).hash.split('?')
        assert.equal(address,'#/char/hero')
        assert.equal(new URLSearchParams(query).get('session'),'table')
        assert.equal(new URLSearchParams(query).get('tab'),red?'base':'health')
        if(red){
          await tap(page,82,516)
          if(process.argv.includes('--master-death')){
            await shot('death')
            const [rolled]=await Promise.all([
              page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===base+'/red-roll',{timeout:9000}),
              tap(page,281,511)
            ])
            assert.ok(rolled.ok())
            const packet=rolled.request().postDataJSON()
            assert.equal(packet.kind,'death')
            assert.equal(packet.sessionUuid,'table')
            assert.equal(packet.luck??0,0)
            const failed=await (await player.request.get(base)).json()
            assert.deepEqual(failed.data.values.health,{...original.data.values.health,deathSavePenalty:3,dead:true})
            await shot('failed')
            await tap(page,82,516)
          }
          await shot('revive')
          await tap(page,128,426)
          await page.keyboard.press('Control+a')
          await page.waitForTimeout(200)
          await page.keyboard.insertText('5')
          await shot('selected-hp')
          const [response]=await Promise.all([
            page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===base+'/data',{timeout:9000}),
            tap(page,275,543)
          ])
          assert.ok(response.ok())
          await shot('restored')
          const health=(await (await player.request.get(base)).json()).data.values.health
          assert.deepEqual(health,{...original.data.values.health,current:5,dead:false,deathSavePenalty:0})
        }else{
          await tap(page,150,602)
          const [response]=await Promise.all([
            page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===base+'/data',{timeout:9000}),
            tap(page,187,749)
          ])
          assert.ok(response.ok())
          await shot('restored')
          const hp=(await (await player.request.get(base)).json()).data.values.hp
          assert.deepEqual(hp,{...original.data.values.hp,current:5,ds_success:0,ds_failure:0})
        }
      }
      await isolated()
      const restored=await (await player.request.get(base)).json()
      assert.equal(restored.version,original.version+1+Number(red && process.argv.includes('--master-death')))
      const deadline=Date.now()+10000
      let record
      do{
        record=JSON.parse((await stored(player,8))[0]??'null')
        if(record?.sheet?.version===restored.version)break
        await player.waitForTimeout(150)
      }while(Date.now()<deadline)
      assert.equal(record?.sheet?.version,restored.version)
      assert.deepEqual(record.sheet.data,restored.data)
      assert.deepEqual(errors,[])
      console.log(prefix,'restored and observed on the owner sheet')
      return
    }
    if(red && process.argv.includes('--master-roll')){
      await tap(page,118,146)
      await shot('skills')
      await tap(page,344,594)
      await shot('roll')
      const packets=[]
      await page.route(base+'/red-roll',async route=>{
        packets.push(route.request().postData())
        if(packets.length===1){
          const committed=await route.fetch()
          assert.ok(committed.ok())
          await route.abort('failed')
        }else await route.continue()
      })
      await tap(page,301,433)
      await tap(page,287,578)
      await page.waitForTimeout(1000)
      await shot('pending')
      assert.equal(packets.length,1)
      assert.equal(JSON.parse(packets[0]).sessionUuid,'table')
      assert.equal(JSON.parse(packets[0]).luck,1)
      await isolated()
      await tap(page,29,71)
      await shot('guard')
      assert.ok(page.url().includes('/char/hero'))
      await page.keyboard.press('Escape')
      await page.waitForTimeout(600)
      const [receipt]=await Promise.all([
        page.waitForResponse(r=>r.url()===base+'/red-roll'&&r.ok(),{timeout:10000}),
        tap(page,144,218),
      ])
      assert.equal(packets.length,2)
      assert.equal(packets[0],packets[1])
      const saved=await (await player.request.get(base)).json()
      assert.equal(saved.version,original.version+1)
      assert.equal(saved.data.values.luck.current,original.data.values.luck.current-1)
      assert.equal((await receipt.json()).version,saved.version)
      await shot('result')
      await isolated()
      assert.deepEqual(errors,[])
      console.log('RED roll recovered with the same action and one luck point spent')
      return
    }
    if(process.argv.includes('--master-conflict')){
      // Both editors start at one revision. Hold only the master's write until
      // the player commits a different value to exactly the same field.
      let playerResult
      await page.route(base+'/data',async route=>{
        playerResult=await edit(player,false,'Player first')
        await route.continue()
      },{times:1})
      await edit(page,true,'Master second',true)
      await page.waitForTimeout(1400)
      await shot('conflict')
      assert.equal(playerResult.version,original.version+1)
      assert.equal(name(playerResult),'Player first')
      assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,2)
      await isolated()
      assert.ok((await page.request.delete(room+'/participants/27')).ok())
      await page.waitForTimeout(1800)
      await shot('revoked-pending')
      assert.equal((await page.request.get(base)).status(),403)
      assert.deepEqual((await (await player.request.get(base)).json()).data,playerResult.data)
      assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,2)
      await isolated()
      assert.deepEqual(errors,[])
      console.log(prefix,'concurrent conflict and revocation without replay verified')
      return
    }
    const first=await edit(page,true,'Master edit')
    assert.equal(first.version,original.version+1)
    await shot('saved')
    await isolated()
    const end=Date.now()+10000
    while(Date.now()<end && JSON.parse((await stored(player,8))[0]??'null')?.sheet?.version!==first.version)
      await player.waitForTimeout(160)
    await player.waitForTimeout(950)
    await player.screenshot({path:path.join(output,prefix+'-received.png')})
    const after=JSON.parse((await stored(player,8))[0])
    assert.equal(after.sheet.version,first.version)
    assert.deepEqual(after.sheet.data,first.data)
    let retry=false
    await page.route(base,route=>{retry=true;return route.abort('failed')},{times:1})
    const [refresh,second]=await Promise.all([
      page.waitForResponse(r=>r.url()===base&&r.ok(),{timeout:17000}),
      edit(player,false,'Player edit'),
    ])
    assert.ok(retry)
    assert.equal(second.version,first.version+1)
    assert.deepEqual((await refresh.json()).data,second.data)
    await shot('refreshed')
    await isolated()
    const removed=await page.request.delete(room+'/participants/27')
    assert.ok(removed.ok())
    await page.waitForTimeout(1800)
    await shot('revoked')
    // The fallback page removes the previous sheet and its editor.
    const bottom=await page.screenshot({clip:{x:8,y:510,width:370,height:300}})
    assert.ok(await page.evaluate(async data=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.width
      canvas.height=image.height
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=new Uint32Array(ctx.getImageData(0,0,image.width,image.height).data.buffer)
      return pixels.every(pixel=>pixel===pixels[0])
    },bottom.toString('base64')),'Revoked sheet content remained visible')
    assert.equal((await page.request.get(base)).status(),403)
    assert.deepEqual((await (await player.request.get(base)).json()).data,second.data)
    await isolated()
    assert.equal(requests.filter(r=>r==='PATCH /char/hero/data').length,2)
    console.log(prefix,'edits, refresh retry, isolation and removal verified')
    assert.deepEqual(errors,[])
    assert.ok(requests.includes('GET /sessions/table/live'))
  }finally{await owner.close()}
}
