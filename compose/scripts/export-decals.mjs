// Export the same trusted map artwork as the Vue catalogue to the Compose decoder.
// Re-run after changing the SVG sources. --check only reads local files and uses no browser.
import {createHash} from 'node:crypto'
import {readFileSync,mkdirSync,writeFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {join,resolve} from 'node:path'
import {createRequire} from 'node:module'

const base=resolve(fileURLToPath(new URL('../..',import.meta.url)))
const source=join(base,'frontend/public/images/maps/decals')
const out=join(base,'compose/decals')
const names=['blood-splash','blood-pool','mud','rune','arrow','wanted']
const digest=data=>createHash('sha256').update(data).digest('hex')
const manifest=join(out,'images.json')
if(process.argv.includes('--check')){
  const saved=JSON.parse(readFileSync(manifest,'utf8'))
  for(const name of names) {
    if(digest(readFileSync(join(source,name+'.svg')))!==saved[name]?.svg ||
       digest(readFileSync(join(out,name+'.png')))!==saved[name]?.png)
      throw Error('Refresh Compose map decals using node compose/scripts/export-decals.mjs')
  }
  console.log('Verified '+names.length+' decal textures')
} else {
  const require=createRequire(join(base,'frontend/package.json'))
  const {chromium}=require('playwright')
  const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM || undefined})
  try {
    mkdirSync(out,{recursive:true})
    const page=await browser.newPage()
    await page.route('**/*',r=>r.abort())
    const saved={}
    for(const name of names){
      const svg=readFileSync(join(source,name+'.svg'))
      const data=await page.evaluate(async encoded=>{
        const image=new Image()
        image.src='data:image/svg+xml;base64,'+encoded
        await image.decode()
        const canvas=document.createElement('canvas')
        canvas.width=canvas.height=256
        const context=canvas.getContext('2d')
        context.drawImage(image,0,0,256,256)
        const alpha=context.getImageData(0,0,256,256).data.filter((_,i)=>i%4===3)
        if(!alpha.some(v=>v>100) || !alpha.some(v=>v===0)) throw Error('Unexpected artwork')
        return canvas.toDataURL('image/png').split(',')[1]
      },svg.toString('base64'))
      const png=Buffer.from(data,'base64')
      writeFileSync(join(out,name+'.png'),png)
      saved[name]={svg:digest(svg),png:digest(png)}
    }
    writeFileSync(manifest,JSON.stringify(saved,null,2)+'\n')
  } finally {await browser.close()}
}
