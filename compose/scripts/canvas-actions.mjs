import assert from 'node:assert/strict'

// Sample the actual filled action inside the Compose canvas. Do not retry
// the click, which may be a non-idempotent command.
export async function waitForPrimaryAction(page,x,y){
  const deadline=Date.now()+8000
  while(true){
    const sample=await page.screenshot({clip:{x:x-20,y:y-14,width:40,height:29}})
    const ready=await page.evaluate(async data=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,40,29).data
      let active=0
      for(let i=0;i<pixels.length;i+=4)if(pixels[i+2]>180 && pixels[i+2]-pixels[i+1]>70)active++
      return active>450
    },sample.toString('base64'))
    if(ready)break
    assert.ok(Date.now()<deadline,'primary action did not become available at '+x+','+y)
    await page.waitForTimeout(100)
  }
}
