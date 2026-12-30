import {waitForCanvasLabel} from './canvas-actions.mjs'

export function levelNavigation(page,origin,hero,tap){
  const visit=async()=>{
    await page.goto(origin+'/char/'+hero,{waitUntil:'domcontentloaded'})
    await page.waitForSelector('canvas')
    await page.waitForSelector('#dnd-loading',{state:'detached'})
    await page.waitForTimeout(2100)
  }
  const settings=async()=>{
    await waitForCanvasLabel(page,{x:168,y:36,width:63,height:25},40)
    await tap(page,356,38)
    await waitForCanvasLabel(page,{x:121,y:309,width:116,height:16})
  }
  return {visit,settings}
}
