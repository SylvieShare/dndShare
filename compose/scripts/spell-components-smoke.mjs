import assert from 'node:assert/strict'

export function configureSpellComponents({items,hero}) {
  const spell=items.find(item=>item.id===151)
  spell.data.components={v:true,s:true,m:'бриллианты, стоящие в сумме 300 зм, расходуемые заклинанием'}
  hero.data.values.spells.tabs[0].spells=[{id:151,key:'archive',prepared:true}]
}

export async function waitForMaterialCost(page) {
  const deadline=Date.now()+8000
  for(;;){
    const snapshot=await page.locator('body').ariaSnapshot()
    if(/300\s*зм/.test(snapshot))return snapshot
    assert.ok(Date.now()<deadline,'The spell component menu did not show the explicit material cost at '+page.url())
    await page.waitForTimeout(100)
  }
}

export async function spellComponentsSmoke(page,origin,shot,requests,{direct=false}={}) {
  assert.equal(new URL(origin).hostname,'127.0.0.1')
  const trigger=page.getByRole('button',{name:'Компоненты заклинания: В · С · М',exact:true})
  const snapshot=()=>page.locator('body').ariaSnapshot()
  const price=/300\s*зм/
  for(const [name,route] of [
    ['catalogue','/handbook/objects/5?sourceVersionId=1&item=151'],
    ['sheet','/char/hero?tab=spells'],
  ]){
    await page.goto(origin+(direct?'':'/#')+route)
    // The development server opens sheets through hash navigation. A release
    // deep link already starts a fresh document at the real path.
    if(!direct && name==='sheet')await page.reload()
    await trigger.waitFor({timeout:15000})
    // The sheet can expose controls while its tab entry animation is still running.
    await page.waitForTimeout(600)
    const address=page.url()
    assert.doesNotMatch(await snapshot(),price,'The price belongs in the popup')
    const bounds=await trigger.boundingBox()
    assert.ok(bounds,'No bounds for component trigger at '+address)
    await page.mouse.click(bounds.x+bounds.width/2,bounds.y+bounds.height/2,{delay:65})
    const opened=await waitForMaterialCost(page).catch(async error=>{
      await shot(name+'-menu-failure')
      throw error
    })
    for (const text of ['расходуемые заклинанием','Вербальный компонент: магические слова',
      'Соматический компонент: жесты свободной рукой']) assert.ok(opened.includes(text),text)
    await page.waitForTimeout(300)
    await shot(name)
    await page.keyboard.press('Escape')
    const deadline=Date.now()+5000
    while(price.test(await snapshot())){
      assert.ok(Date.now()<deadline,'Escape left the material cost in the accessibility tree')
      await page.waitForTimeout(100)
    }
    assert.equal(page.url(),address)
  }
  assert.ok(!requests.some(request=>/^(PUT|POST|DELETE|PATCH) \/char\//.test(request)))
}
