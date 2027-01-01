import assert from 'node:assert/strict'
import {join} from 'node:path'
import {waitForCanvasLabel} from './canvas-actions.mjs'
import {fillV20,identity,v20Key,expectV20Draft} from './v20-review.mjs'

// A real browser composition can commit before the first animation frame.
// Every sample starts with empty local storage; no customer input is inspected.
export async function checkV20Input(browser,origin,dir,report){
  const runs=report.inputRuns=[]
  for(let i=0;i<12;i++){
    const delay=[650,180,60][i%3]
    const page=await browser.newPage({locale:'ru-RU',serviceWorkers:'block',viewport:{width:390,height:1280}})
    page.on('pageerror',error=>report.errors.push(error.message))
    try{
      await page.goto(origin+'/chars/new/vtm-v20')
      await page.waitForSelector('canvas')
      await waitForCanvasLabel(page,{x:18,y:80,width:140,height:45})
      await fillV20(page,async(p,x,y)=>{
        await p.mouse.click(x,y,{delay:50})
        await p.waitForTimeout(delay)
      })
      const check=expected=>expectV20Draft(page,v20Key,expected)
      await check(identity)
      // A genuine second commit of the same text must survive unchanged.
      await page.keyboard.press('End')
      await page.keyboard.insertText(identity.notes)
      await check({...identity,notes:identity.notes+identity.notes})
      if(i===0 && browser.browserType().name()==='firefox'){
        await page.keyboard.press('Control+a')
        await page.keyboard.insertText('Луна')
        await check({...identity,notes:'Луна'})
        // Synthetic IME updates span separate animation frames, unlike
        // Playwright's one-shot keyboard.insertText composition.
        await page.evaluate(async()=>{
          let field=document.activeElement
          while(field.shadowRoot?.activeElement)field=field.shadowRoot.activeElement
          if(!field.classList.contains('compose-backing-field'))throw Error('Missing active notes field')
          const send=(type,data)=>field.dispatchEvent(new CompositionEvent(type,{bubbles:true,composed:true,data}))
          const render=()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(()=>requestAnimationFrame(resolve))))
          send('compositionstart','')
          for(const data of ['月','月光']){
            send('compositionupdate',data)
            field.dispatchEvent(new InputEvent('beforeinput',{data,inputType:'insertCompositionText',
              isComposing:true,bubbles:true,composed:true}))
            await render()
          }
          send('compositionend','月光')
        })
        await check({...identity,notes:'Луна月光'})
        report.multiFrameCommit=true
      }
      runs.push({delay,fields:8,repeated:true})
    }catch(error){
      await page.screenshot({path:join(dir,'input-'+i+'.png')})
      throw error
    }finally{
      await page.context().close()
    }
  }
  assert.deepEqual(report.errors,[])
}
