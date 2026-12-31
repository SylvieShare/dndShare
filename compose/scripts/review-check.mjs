// Run from compose after visual-review.mjs. All images are embedded, so
// the review must remain usable with external network requests blocked.
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import {fileURLToPath,pathToFileURL} from 'node:url'
import {createRequire} from 'node:module'

const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..')
const {chromium}=createRequire(import.meta.url)('playwright')
const dir=path.resolve(process.argv[2]||path.join(root,'build/review'))
const source=JSON.parse(fs.readFileSync(path.join(dir,'results.json'),'utf8'))
const keys=[...new Set(source.map(row=>row.key))]
const sizes=[390,834,1440]
assert.equal(source.length,keys.length*sizes.length*2)
assert.ok(keys.length>0)
assert.deepEqual(source.filter(s=>s.warnings.length),[])
const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM || undefined})
try {
  const page=await browser.newPage({viewport:{width:1366,height:960}})
  const issues=[]
  page.on('pageerror',err=>issues.push(err.message))
  await page.route(/^https?:/,route=>{issues.push('external request');return route.abort()})
  await page.goto(pathToFileURL(path.resolve(dir,'review.html')).href)
  assert.equal(await page.locator('nav button').count(),keys.length)
  for(const width of sizes){
    await page.locator('#size').selectOption(String(width))
    const labels=await page.locator('nav button').evaluateAll(nodes=>Object.fromEntries(nodes.map(el=>[el.dataset.key,el.textContent])))
    for(const entry of source.filter(s=>s.width===width))assert.equal(labels[entry.key],entry.title)
  }
  await page.locator('#compare').click()
  const measured=await page.evaluate(async({keys,sizes})=>{
    const out=[]
    const dimensions=document.getElementById('size')
    const canvas=document.getElementById('delta')
    for(const width of sizes) {
      dimensions.value=String(width)
      dimensions.dispatchEvent(new Event('change'))
      for(const key of keys){
        const button=[...document.querySelectorAll('nav button')].find(el=>el.dataset.key===key)
        button.click()
        const until=performance.now()+8000
        while(canvas.dataset.mean===undefined) {
          if(performance.now()>until)throw Error('Cannot compare '+key+' at '+width)
          await new Promise(resolve=>requestAnimationFrame(resolve))
        }
        if(canvas.width!==width||canvas.hidden)throw Error('Unexpected image dimensions')
        out.push({key,title:button.textContent,width,height:canvas.height,mean:Number(canvas.dataset.mean)})
      }
    }
    return out
  },{keys,sizes})
  for(const sample of measured){
    const pair=source.filter(s=>s.key===sample.key&&s.width===sample.width&&s.height===sample.height)
    assert.deepEqual(pair.map(p=>p.client),[0,1])
    assert.ok(Number.isFinite(sample.mean)&&sample.mean>=0&&sample.mean<=255)
  }
  await page.locator('#mode').click()
  assert.ok(await page.locator('#slider').isVisible())
  assert.ok(await page.locator('#differences').isHidden())
  await page.setViewportSize({width:390,height:915})
  await page.locator('#compare').click()
  await page.locator('#delta[data-mean]').waitFor()
  assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
  assert.deepEqual(issues,[])
  fs.writeFileSync(path.join(dir,'metrics.json'),JSON.stringify(measured,null,2))
  console.log('Offline review checked, identical dimensions in',measured.length,'pairs')
} finally { await browser.close() }
