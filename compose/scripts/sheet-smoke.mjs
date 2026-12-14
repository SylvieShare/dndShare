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
  await page.goto(url+'#/char/hero/print')
  await page.waitForTimeout(1400)
  // Capture the static print document without opening the OS print dialog.
  await page.evaluate(()=>{
    const append = document.body.appendChild.bind(document.body)
    document.body.appendChild = node=>{
      if(node.tagName==='IFRAME') {
        window.printMarkup=node.srcdoc
        return node
      }
      return append(node)
    }
  })
  await page.mouse.click(1340,30)
  await page.waitForFunction(()=>window.printMarkup!==undefined,null,{timeout:5000})
  const html = await page.evaluate(()=>window.printMarkup)
  assert.ok(html.includes('Аделина') && html.includes('Футляр') && html.includes('Мел'))
  assert.ok(!html.includes('<script'))
  await page.reload()
  await page.waitForSelector('canvas')
}
