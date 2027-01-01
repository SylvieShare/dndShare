import assert from 'node:assert/strict'
import {captureWizardStage} from './wizard-picks-review.mjs'
import {wizardRecord} from './wizard-choices-smoke.mjs'

export const v20Key='account:7:wizard:3'
export const identity={char_name:'Мира',clan:'Тореадор',nature:'Художник',mask:'Мечтатель',
  persona:'Архивариус',sire:'Роза',clan_weakness:'Красота',notes:'Ключ в архиве'}

// The canvas is updated before IndexedDB has committed every field.
// Do not repeat the input or submit the character while waiting for storage.
export async function expectV20Draft(page,key,expected=identity){
  const read=async()=>{
    const draft=await wizardRecord(page,key)
    return {char_name:draft?.name,...draft?.persona}
  }
  const deadline=Date.now()+5000
  let value
  do{
    value=await read()
    if(Object.entries(expected).every(([k,v])=>value[k]===v))break
    await page.waitForTimeout(100)
  }while(Date.now()<deadline)
  assert.deepEqual(value,expected,'V20 draft did not settle')
  await page.waitForTimeout(180)
  assert.deepEqual(await read(),expected,'V20 draft changed after saving')
}

export async function fillV20(page,tap){
  await page.setViewportSize({width:390,height:1280})
  await page.waitForTimeout(700)
  // Read the vertical spans of the eight input backgrounds. Label heights
  // vary across platforms and the two media pickers can change height.
  const strip=await page.screenshot({clip:{x:310,y:80,width:1,height:1100},scale:'css'})
  const rows=await page.evaluate(async data=>{
    const image=new Image()
    image.src='data:image/png;base64,'+data
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=1
    canvas.height=image.height
    const ctx=canvas.getContext('2d')
    ctx.drawImage(image,0,0)
    const rgba=ctx.getImageData(0,0,1,image.height).data
    const centers=[]
    let top
    for(let i=0;i<image.height;i++){
      const red=rgba[i*4]
      if(red>=43&&red<=54)top??=i
      else if(top!=null){
        if(i-top>26)centers.push(80+Math.floor((i+top)/2))
        top=null
      }
    }
    return centers
  },strip.toString('base64'))
  assert.equal(rows.length,Object.keys(identity).length,JSON.stringify(rows))
  for(const [i,value] of Object.values(identity).entries()){
    await tap(page,112,rows[i])
    await page.keyboard.insertText(value)
    await page.waitForTimeout(180)
  }
}

export async function reviewV20(page,origin,client,save,sizes){
  await page.setViewportSize({width:390,height:915})
  if(client){
    await page.goto(origin+'/#/chars/new/vtm-v20')
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2300)
  }else{
    // Vue creates V20 through the character list modal. The standalone
    // /chars/new route only supports the D&D and RED workspaces.
    await page.goto(origin+'/chars')
    await page.getByRole('button',{name:/Новый/}).first().click({timeout:8000})
    await page.getByText('Vampire V20',{exact:true}).first().click({timeout:5000})
    await page.getByPlaceholder('Введите имя...').waitFor({timeout:5000})
  }
  await captureWizardStage(page,save,sizes,'v20-empty','V20 · создание')
  if(client){
    await fillV20(page,(p,x,y)=>p.mouse.click(x,y,{delay:40}))
    await expectV20Draft(page,v20Key)
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(2000)
  }else{
    await page.getByPlaceholder('Введите имя...').fill(identity.char_name)
    await page.getByPlaceholder('Введите имя...').blur()
  }
  await captureWizardStage(page,save,sizes,'v20-named','V20 · перед созданием')
}
