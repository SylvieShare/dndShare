export async function bluePixels(page){
  const png=(await page.screenshot()).toString('base64')
  return page.evaluate(async png=>{
    const image=new Image()
    image.src='data:image/png;base64,'+png
    await image.decode()
    const canvas=document.createElement('canvas')
    canvas.width=image.width
    canvas.height=image.height
    const ctx=canvas.getContext('2d')
    ctx.drawImage(image,0,0)
    const width=image.width-65
    const pixels=ctx.getImageData(25,325,width,315).data
    let blue=0
    for(let i=0;i<pixels.length;i+=4){
      const [r,g,b]=[pixels[i],pixels[i+1],pixels[i+2]]
      if(b>105&&g>70&&b>r*1.4&&b>g*1.07)blue++
    }
    return blue
  },png)
}
export async function waitForBlue(page){
  for(let i=0;i<60;i++){
    if(await bluePixels(page)>175)return
    await page.waitForTimeout(140)
  }
  throw Error('Published texture was not visible')
}
