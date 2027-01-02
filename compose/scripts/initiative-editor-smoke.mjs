import assert from 'node:assert/strict'

export async function initiativeEditorSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/sessions/table/encounter'
  const read=async()=>await (await page.request.get(endpoint)).json()
  const writes=()=>requests.filter(row=>row==='PATCH /sessions/table/encounter').length
  const button=(name,exact=typeof name==='string')=>page.getByRole('button',{name,exact})
  const field=page.getByRole('textbox',{name:'Значение инициативы',exact:true})
  const enabled=target=>target.and(page.locator(':not([aria-disabled="true"]):not(:disabled)'))
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/sessions/table?view=combat')
  await page.waitForSelector('canvas')
  async function press(target) {
    // The accessible element describes the hit box. The canvas receives the actual pointer.
    await enabled(target).waitFor({timeout:10000})
    const bounds=await target.boundingBox()
    assert.ok(bounds)
    await page.mouse.click(bounds.x+bounds.width/2,bounds.y+bounds.height/2,{delay:70})
  }
  async function openRow(name) {
    const item=button(new RegExp(name)).filter({hasText:name}).first()
    await item.waitFor({timeout:10000})
    // Click the title band. The center of a compact row belongs to its health button.
    const bounds=await item.boundingBox()
    assert.ok(bounds)
    await page.mouse.click(bounds.x+bounds.width*.42,bounds.y+24,{delay:60})
  }
  async function openField(name) {
    await press(button(new RegExp('^Инициатива · '+name+' · ')))
    await field.waitFor({timeout:8000})
    assert.equal(await button('Сохранить').isEnabled(),false)
    await page.waitForTimeout(380)
  }
  async function type(value) {
    await press(field)
    // Let Compose attach its browser text input before sending keyboard events.
    await page.waitForTimeout(120)
    await page.keyboard.press('Control+a')
    await page.keyboard.press('Backspace')
    await page.waitForTimeout(100)
    await page.keyboard.type(value,{delay:65})
    await field.filter({hasText:new RegExp('^'+value+'$')}).waitFor({timeout:5000}).catch(async error=>{
      await capture('initiative-input')
      console.error(await field.textContent(),await page.evaluate(()=>{
        const element=document.activeElement
        return {tag:element?.tagName,role:element?.getAttribute('role'),rect:element?.getBoundingClientRect()?.toJSON()}
      }))
      throw error
    })
  }
  async function save() {
    const saveButton=enabled(button('Сохранить'))
    await saveButton.waitFor({timeout:6000}).catch(async error=>{
      await capture('initiative-unsaved')
      throw error
    })
    const response=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint&&r.ok(),{timeout:8000})
    await press(saveButton)
    await response
    await field.waitFor({state:'detached',timeout:8000})
    return (await read()).data
  }

  const initial=await read()
  await openField('Лиса')
  await type('4')
  await press(button('Сменить знак инициативы'))
  await capture('initiative-negative')
  const negative=await save()
  assert.equal(negative.combatants.find(row=>row.uid==='actor-2').initiative,-4)
  assert.equal(negative.round,initial.data.round)
  assert.equal(negative.turnIndex,1)
  assert.equal(writes(),1)

  await openField('Грифон')
  await type('5')
  await press(button('Отмена'))
  await field.waitFor({state:'detached',timeout:8000})
  assert.equal(writes(),1)
  await openField('Грифон')
  await type('0')
  const zero=await save()
  assert.equal(zero.combatants.find(row=>row.uid==='actor-0').initiative,0)
  assert.equal(zero.turnIndex,0,'Changing a different participant must keep the active participant')
  assert.equal(zero.round,initial.data.round)

  await openField('Лиса')
  await press(button('Очистить'))
  const cleared=await save()
  assert.equal(cleared.combatants.find(row=>row.uid==='actor-2').initiative,null)
  assert.equal(cleared.turnIndex,0)
  assert.equal(writes(),3)

  await press(button('Завершить бой'))
  const stopped=page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint&&r.ok(),{timeout:8000})
  await press(button('Завершить'))
  await stopped
  await button('Начать бой').waitFor({timeout:8000})
  await openRow('Лиса')
  const surprise=button('Застигнут врасплох')
  await surprise.waitFor({timeout:8000})
  // The popup opens at the pointer and scales around that point on entry.
  await page.waitForTimeout(280)
  await Promise.all([
    page.waitForResponse(r=>r.request().method()==='PATCH'&&r.url()===endpoint&&r.ok(),{timeout:8000}),
    press(surprise),
  ]).catch(async error=>{
    await capture('initiative-surprise-menu')
    throw error
  })
  assert.equal((await read()).data.combatants.find(row=>row.uid==='actor-2').surprised,true)
  await capture('initiative-surprise')
  assert.match(await page.locator('body').ariaSnapshot(),/Врасплох/)
  assert.equal(writes(),5)
  assert.ok(requests.every(path=>path!=='POST /sessions/table/events'),'Manual edits must not record a dice roll')
}
