import assert from 'node:assert/strict'

// Inspect the rendered canvas rather than repeating the command that opened it.
export function waitForPrimaryAction(page,x,y){
  return waitForCanvas(page,{x:x-20,y:y-14,width:40,height:29},'primary action',450)
}

export function waitForCanvasLabel(page,clip,minPixels=60){
  return waitForCanvas(page,clip,'label',minPixels)
}

// Dialog height varies with the consequences of the action. Locate the
// primary button within the expected footer range, away from text links.
export async function primaryActionY(page,x,top,bottom){
  const clip={x:x-42,y:top,width:84,height:bottom-top}
  const row=await waitForCanvas(page,clip,'button row',38)
  return top+row
}

async function waitForCanvas(page,clip,kind,minPixels){
  const deadline=Date.now()+8000
  while(true){
    const sample=await page.screenshot({clip})
    const ready=await page.evaluate(async ({data,kind,minPixels})=>{
      const image=new Image()
      image.src='data:image/png;base64,'+data
      await image.decode()
      const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
      canvas.width=image.width
      canvas.height=image.height
      ctx.drawImage(image,0,0)
      const pixels=ctx.getImageData(0,0,image.width,image.height).data
      if(kind==='button row'){
        const rows=[]
        for(let y=0;y<image.height;y++){
          let count=0
          for(let x=0;x<image.width;x++){
            const i=(y*image.width+x)*4
            if(pixels[i+2]>180 && pixels[i+2]-pixels[i+1]>70)count++
          }
          rows.push(count>=minPixels)
          // Sample the top and bottom padding. White label glyphs can
          // interrupt several consecutive rows through the centre.
          if(y>=30 && rows.slice(y-30,y-25).every(Boolean) &&
              rows.slice(y-4,y+1).every(Boolean))return y-15
        }
        return false
      }
      let active=0
      for(let i=0;i<pixels.length;i+=4){
        const [r,g,b]=[pixels[i],pixels[i+1],pixels[i+2]]
        if(kind==='label' ? Math.min(r,g,b)>175 : b>180 && b-g>70)active++
      }
      return active>minPixels
    },{data:sample.toString('base64'),kind,minPixels})
    if(ready)return ready
    assert.ok(Date.now()<deadline,kind+' did not become available at '+clip.x+','+clip.y)
    await page.waitForTimeout(100)
  }
}
