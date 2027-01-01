import assert from 'node:assert/strict'
import {writeFileSync} from 'node:fs'
import {join} from 'node:path'

const files=['tab_stats','tab_weapon','tab_magic','tab_features','tab_inventory','tab_identity',
  'metric_armor','metric_speed','metric_initiative','metric_proficiency','metric_states']

// A new page prevents the character list from priming a cold wizard deep link.
export async function sheetArtSmoke(browser,url,output) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const context=await browser.newContext({locale:'ru-RU',viewport:{width:390,height:915},serviceWorkers:'block'})
  try{
    const page=await context.newPage()
    const requests=[],errors=[]
    page.on('pageerror',err=>errors.push(err.message))
    let phase='wizard'
    const tracked=[...files,'tab_diary','tab_history']
    await page.route('**/drawable/*.webp',async route=>{
      const key=new URL(route.request().url()).pathname.split('/').pop().replace(/\.webp$/,'')
      if(tracked.includes(key)){
        requests.push({key,phase})
        await new Promise(resolve=>setTimeout(resolve,1500))
      }
      await route.continue().catch(()=>{})
    })
    await page.goto(url+'#/chars/new')
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2000)
    await page.evaluate(()=>new Promise((resolve,reject)=>{
      const open=indexedDB.open('dndshare-compose',1)
      open.onerror=()=>reject(open.error)
      open.onsuccess=()=>{
        const db=open.result
        const tx=db.transaction('records','readwrite')
        tx.objectStore('records').put(JSON.stringify({
          editionId:1,version:'2014',step:5,name:'Астра',selected:{race:50,charClass:51,background:52},
          assignments:{STR:0,DEX:1,CON:2,INT:3,WIS:4,CHA:5}
        }),'account:7:wizard:1')
        tx.oncomplete=()=>{db.close();resolve()}
        tx.onerror=()=>reject(tx.error)
      }
    }))
    requests.length=0
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2600)
    phase='preview'
    await page.mouse.click(207,881)
    await page.waitForURL(url+'#/chars/preview',{timeout:6000})
    const first=await firstSheetFrame(page,output,'preview')
    await page.waitForTimeout(1700)
    const settled=await firstSheetFrame(page,output,'settled')
    writeFileSync(join(output,'sheet-art.json'),JSON.stringify({requests,first,settled,errors},null,2))
    assert.deepEqual(errors,[])
    assert.deepEqual(settled.missing,[],'Missing settled artwork')
    assert.deepEqual(first.missing,[],'Missing artwork when the sheet first appeared')
    assert.deepEqual(requests.map(row=>row.key).sort(),[...files].sort())
    assert.ok(requests.every(row=>row.phase==='wizard'))

    await page.goto('about:blank')
    requests.length=0
    phase='list'
    await page.goto(url+'#/chars')
    await page.waitForSelector('canvas')
    await page.waitForTimeout(3000)
    phase='sheet'
    await page.mouse.click(190,350)
    await page.waitForURL(url+'#/char/hero',{timeout:6000})
    const sheet=await firstSheetFrame(page,output,'sheet')
    writeFileSync(join(output,'sheet-art-list.json'),JSON.stringify({requests,sheet,errors},null,2))
    assert.deepEqual(errors,[])
    assert.deepEqual(sheet.missing,[])
    assert.deepEqual(requests.map(row=>row.key).sort(),[...files,'tab_diary'].sort())
    assert.ok(requests.every(row=>row.phase==='list'))

    // No character list on a cold deep link. Start the interface artwork even
    // while the profile check is pending, without reading a private sheet early.
    await page.goto('about:blank')
    requests.length=0
    phase='checking'
    await page.route('**/api/user/checkAuth',async route=>{
      await new Promise(resolve=>setTimeout(resolve,3000))
      phase='authenticated'
      await route.continue()
    })
    await page.goto(url+'#/char/hero')
    await page.waitForSelector('canvas')
    const direct=await firstSheetFrame(page,output,'direct')
    writeFileSync(join(output,'sheet-art-direct.json'),JSON.stringify({requests,direct,errors},null,2))
    assert.deepEqual(errors,[])
    assert.deepEqual(direct.missing,[])
    assert.deepEqual(requests.map(row=>row.key).sort(),[...files,'tab_diary'].sort())
    assert.ok(requests.every(row=>row.phase==='checking'))
  }finally{await context.close()}
}

export async function firstSheetFrame(page,output,name,offset=0){
  const start=Date.now()
  do{
    const shot=await page.screenshot()
    const frame=await page.evaluate(async ({data,saved,offset})=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas')
      canvas.width=image.naturalWidth
      canvas.height=image.naturalHeight
      const ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      function count(x,y,w,h,match){
        const pixels=ctx.getImageData(x,y+offset,w,h).data
        let n=0
        for(let i=0;i<pixels.length;i+=4) if(match(pixels[i],pixels[i+1],pixels[i+2]))n++
        return n
      }
      // Ignore the incoming slide until both the HP gem and the strength stripe are visible.
      if(count(115,28,58,44,(r,g,b)=>g>110&&g>r+35)<35 ||
        count(17,232,11,72,(r,g,b)=>r>130&&r>g+28)<15) return null
      const missing=[]
      const ink=(r,g,b)=>Math.max(r,g,b)>93
      const centers=saved?[44,107,151,195,239,283,327,370]:[49,116,165,214,263,312,361]
      for(const [i,x] of centers.entries()){
        if(count(x-12,155,24,28,ink)<20) missing.push('tab-'+i)
      }
      for(const [i,x] of [20,85,150,214,357].entries()){
        if(count(x-10,90,20,27,ink)<18) missing.push('metric-'+i)
      }
      // The controlled catalogue fixture uses a dark hood glyph. Blank tiles
      // and the unillustrated stat text have no dark strokes in this region.
      const dictionaryIcons=[257,385,588,676].map(y=>
        count(36,y-20,40,40,(r,g,b)=>Math.max(r,g,b)<37))
      return {missing,dictionaryIcons}
    },{data:shot.toString('base64'),saved:['sheet','offline','direct'].includes(name),offset})
    if(frame){
      writeFileSync(join(output,'sheet-art-'+name+'.png'),shot)
      return {...frame,elapsed:Date.now()-start}
    }
  }while(Date.now()-start<6000)
  throw new Error('Sheet body did not appear')
}
