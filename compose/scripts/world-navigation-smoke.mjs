import assert from 'node:assert/strict'

export function configureWorldNavigation({world}){
  for(let i=1;i<=24;i++)world.locations.push({id:100+i,name:'Quay '+i,
    kind:'building',sortOrder:10+i,relations:[],scenarioUsages:[]})
}

// Start at a nested room. Filtering hides that selection, leaving no cursor.
export async function worldNavigationSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const root=url+'api/sessions/table/'
  const location=id=>url+'#/sessions/table?view=locations&location='+id
  const start=requests.length
  await page.setViewportSize({width:1440,height:980})
  const ready=page.waitForResponse(r=>r.url()===root+'world' && r.ok(),{timeout:15000})
  await page.goto(location(43))
  await ready
  await capture('world-direct-room',1200)
  async function filter(){
    await page.mouse.click(552,192)
    await page.waitForTimeout(360)
    await page.keyboard.type('Quay',{delay:50})
    await page.waitForTimeout(420)
  }
  async function arrow(key,id) {
    await page.keyboard.press(key)
    await page.waitForTimeout(400)
    assert.equal(page.url(),location(id))
  }
  await filter()
  await arrow('ArrowUp',124)
  await capture('world-search-tail')
  await arrow('ArrowDown',124)
  await arrow('ArrowUp',123)
  await page.goto(location(43))
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1900)
  await filter()
  await arrow('ArrowDown',101)
  for(let id=102;id<=118;id++)await arrow('ArrowDown',id)
  await capture('world-search-edge')
  // A full selected row should remain at the lower edge when walking down,
  // even when the previous row was the last fully visible item.
  const strip=await page.screenshot({clip:{x:445,y:850,width:4,height:66}})
  const selected=await page.evaluate(async data=>{
    const image=new Image()
    image.src='data:image/png;base64,'+data
    await image.decode()
    const canvas=document.createElement('canvas')
    const ctx=canvas.getContext('2d')
    ctx.drawImage(image,0,0)
    const rgba=ctx.getImageData(0,0,1,image.height).data
    let tinted=0
    for(let i=0;i<rgba.length;i+=4)if(rgba[i]>rgba[i+1]+12 && rgba[i]>rgba[i+2]+12)tinted++
    return tinted
  },strip.toString('base64'))
  assert.ok(selected>=43,'Selected row visible at bottom: '+selected)
  await page.setViewportSize({width:390,height:844})
  await capture('world-search-phone',700)
  assert.ok(!requests.slice(start).some(row=>/^(PATCH|POST|DELETE|PUT) \/sessions\/table\//.test(row)))
}
