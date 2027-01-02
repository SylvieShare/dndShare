import assert from 'node:assert/strict'

// The web semantics mirror exposes labels. Keyboard focus itself is inside the Compose canvas.
export async function sheetKeyboardSmoke(page,shot){
  const control=name=>page.getByRole('button',{name,exact:true})
  const strength='Проверка · Сила · -1 · значение 9'
  const save='Спасбросок · Сила · -1'
  const athletics='Проверка · Атлетика · -1'
  const profile=control('Меню персонажа · Аделина')
  const name=control('Аделина')
  const health=control('Хиты 21 из 29, временные +2')
  const menuTitle='Сила — спасбросок'
  const menu=page.getByText(menuTitle,{exact:true})
  const menuArea=()=>page.screenshot({clip:{x:31,y:330,width:8,height:112}})
  const tab=()=>new URL(page.url()).hash.split('?')[1]||''
  await Promise.all([profile,name,health,control(strength),control(save),control(athletics),
    control('Описание · Атлетика')].map(button=>button.waitFor({state:'attached'})))
  assert.equal(await name.getByRole('button',{name:/Хиты/}).count(),0)

  for(let i=0;i<20&&!tab();i++){
    await page.keyboard.press('Tab')
    await page.keyboard.press('ArrowRight')
    await page.waitForTimeout(70)
  }
  await page.waitForURL(url=>url.hash.endsWith('?tab=weapons'))
  await shot('weapon-keyboard')
  await page.keyboard.press('ArrowLeft')
  await page.waitForURL(url=>url.hash==='#/char/hero')
  await control(save).waitFor({state:'attached'})
  await page.getByRole('button',{name:/^Атака/}).first().waitFor({state:'detached'})

  // Start the roll path with the same focus state as a fresh deep link.
  await page.reload()
  await control(save).waitFor({state:'attached'})
  // Follow the rendered focus ring instead of counting controls in an adaptive layout.
  const bounds=await control(save).boundingBox()
  assert.ok(bounds,'The strength save has no bounds')
  const focusArea=()=>page.screenshot({clip:{
    x:Math.floor(bounds.x+10),y:Math.floor(bounds.y+bounds.height/2-3),width:7,height:6,
  }})
  const unfocused=await focusArea()
  for(let i=0;i<24&&(await focusArea()).equals(unfocused);i++){
    await page.keyboard.press('Tab')
    await page.waitForTimeout(120)
  }
  assert.ok(!(await focusArea()).equals(unfocused),'Could not reach the strength save by keyboard')
  await shot('save-focus')
  const closed=await menuArea()
  for(const label of ['save-keyboard','save-restored-focus']){
    await page.keyboard.press('Enter')
    await menu.waitFor({state:'attached'})
    assert.ok((await page.locator('body').ariaSnapshot()).includes(menuTitle))
    await shot(label)
    assert.ok(!(await menuArea()).equals(closed),'The save menu did not open')
    await page.keyboard.press('Escape')
    const deadline=Date.now()+5000
    while(!(await menuArea()).equals(closed)){
      assert.ok(Date.now()<deadline,'Escape did not close the save menu on screen')
      await page.waitForTimeout(100)
    }
    while((await page.locator('body').ariaSnapshot()).includes(menuTitle)){
      assert.ok(Date.now()<deadline,'A closed menu must be absent from the accessibility tree')
      await page.waitForTimeout(100)
    }
  }
}
