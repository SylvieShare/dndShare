import assert from 'node:assert/strict'

// Fixed canvas coordinates refer to the 1440px test layout, synthetic party and catalogue only.
export async function sheetSmoke(page, url) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url + '#/char/hero')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function mutation(operation) {
    const changed = page.waitForResponse(r => r.url() === url+'api/char/hero/data'
      && r.request().method()==='PATCH',{timeout:8000})
    await operation()
    const result = await changed
    assert.equal(result.status(),200)
    await page.waitForTimeout(700)
    return result.request().postDataJSON().patches
  }
  await page.mouse.click(1250,186)
  await page.waitForTimeout(1000)
  const level = await mutation(()=>page.mouse.click(901,641))
  assert.equal(level.find(p=>p.path.join('.')==='values.lvl').value.level,5)
  assert.equal(level.find(p=>p.path.join('.')==='values.hp').value.current,28)
  await page.mouse.click(839,111)
  await page.waitForTimeout(750)
  const moved = await mutation(async()=>{
    await page.mouse.move(588,314)
    await page.mouse.down()
    await page.waitForTimeout(760)
    await page.mouse.move(672,550,{steps:18})
    await page.waitForTimeout(150)
    await page.mouse.up()
  })
  const sections = moved.find(p=>p.path.join('.')==='values.items').value.sections
  assert.deepEqual(sections[0].items.map(i=>i.uid),['rope'])
  assert.deepEqual(sections[1].items.map(i=>[i.uid,i.count]),[['chalk',3]])
  assert.equal(sections[1].slots.chalk,1)
  const html = await printedSheet(page,url,'hero')
  assert.ok(html.includes('Аделина') && html.includes('Футляр') && html.includes('Мел'))
  assert.ok(html.includes('Пассивное восприятие') && html.includes('Ячейки заклинаний'))
  assert.ok(html.includes('Путеводный огонь') && html.includes('Мягкий свет'))
  assert.ok(html.includes('5 ур.') && html.includes('<b>28</b>'))
  const red = await printedSheet(page,url,'runner')
  for (const word of ['Астра','Cyberpunk RED','Навыки','Кибердека','Киберимпланты','Жизненный путь','Способности ролей','Основание · Линия'])
    assert.ok(red.includes(word),'RED print missing '+word)
  const vtm = await printedSheet(page,url,'night')
  for (const word of ['Агата','Присутствие','Тореадор','Царапина','Доллары','Записи хроники'])
    assert.ok(vtm.includes(word),'V20 print missing '+word)
  await page.setViewportSize({width:390,height:915})
  const narrow = await printedSheet(page,url,'hero')
  assert.equal(narrow,html)
  await portraitSmoke(page,url)
  // The portrait cases use transient character endpoints. Leave the final
  // stub before the reload that resets the browser print interception.
  await page.goto(url+'#/char/hero/print')
  await page.reload()
  await page.waitForSelector('canvas')
}

export async function printedSheet(page,url,key) {
  await page.goto(url+'#/char/'+key+'/print')
  await page.waitForTimeout(1400)
  // Capture the static print document without opening the OS print dialog.
  await page.evaluate(()=>{
    delete window.printMarkup
    const append = document.body.appendChild.bind(document.body)
    document.body.appendChild = node=>{
      if(node.tagName==='IFRAME') {
        document.body.appendChild=append
        window.printMarkup=node.srcdoc
        return node
      }
      return append(node)
    }
  })
  const width=page.viewportSize().width
  await page.mouse.click(width===390?316:1044,width===390?34:51)
  await page.waitForFunction(()=>window.printMarkup!==undefined,null,{timeout:5000})
  const html = await page.evaluate(()=>window.printMarkup)
  assert.ok(!html.includes('<script') && html.includes("default-src 'none'"))
  return html
}

// Exercise a local print job with a known colour patch and a broken file.
// New keys keep the ordinary fixture sheets and offline queue independent.
export async function portraitSmoke(page,url) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const png=Buffer.from(await page.evaluate(()=>{
    const patch=document.createElement('canvas')
    patch.width=160;patch.height=200
    const ctx=patch.getContext('2d')
    ctx.fillStyle='#ca2545'
    ctx.fillRect(0,0,160,200)
    ctx.fillStyle='#7edfad'
    ctx.fillRect(0,0,160,20)
    return patch.toDataURL('image/png').split(',')[1]
  }),'base64')
  const print=await page.context().newPage()
  const network=[]
  await print.route('**/*',route=>{network.push(route.request().url());return route.abort()})
  try {
    for(const [index,source] of ['hero','runner','night','hero'].entries()) {
      const bad=index===3
      const key='paper'+index
      const link='/api/storage/images/'+(9800+index)
      const endpoint=url+'api/char/'+key
      const record=await (await page.request.get(url+'api/char/'+source)).json()
      record.uuid=key
      record.id=900+index
      const values=record.data.values
      if (source==='runner') values.identity.avatar={url:link}
      else values.ava={url:link}
      const get=route=>route.fulfill({json:record})
      let requests=0
      const photo=route=>{
        requests++
        return route.fulfill({contentType:'image/png',body:bad ? Buffer.from('unsupported') : png,
          headers:{'cache-control':'no-store'}})
      }
      const path=url.slice(0,-1)+link
      await page.route(endpoint,get)
      await page.route(path,photo)
      try {
        const html=await printedSheet(page,url,key)
        assert.equal(requests,1)
        assert.ok(!html.includes(link))
        if (bad) {
          assert.ok(!html.includes('<img')&&html.includes('Аделина'))
          continue
        }
        assert.ok(html.includes('src=\'data:image/png;base64,'))
        await print.setContent(html)
        const picture=await print.locator('img').evaluate(async image=>{
          await image.decode()
          const target=document.createElement('canvas')
          const ctx=target.getContext('2d')
          ctx.drawImage(image,0,0)
          return [image.naturalWidth,image.naturalHeight,image.parentElement.querySelector('h2').textContent,
            Array.from(ctx.getImageData(80,90,1,1).data)]
        })
        assert.deepEqual(picture.slice(0,3),[160,200,source==='runner'?'Жизненный путь':'Личность'])
        const [r,g,b,a]=picture[3]
        assert.equal(a,255)
        if(source==='hero') assert.ok(Math.max(r,g,b)-Math.min(r,g,b)<=1,'D&D portrait should print in greyscale')
        else assert.deepEqual([r,g,b],[202,37,69])
        const pdf=await print.pdf({format:'A4',preferCSSPageSize:true,printBackground:true})
        assert.equal(pdf.subarray(0,5).toString(),'%PDF-')
        assert.ok(pdf.includes(Buffer.from('/Subtype /Image')))
        assert.deepEqual(network,[])
      } finally {
        await page.unroute(endpoint,get)
        await page.unroute(path,photo)
      }
    }
  } finally { await print.close() }
}
