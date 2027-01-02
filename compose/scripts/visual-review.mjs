// Usage from compose: node scripts/visual-review.mjs <built Vue dist directory>
// Both applications run on loopback with isolated, identical synthetic accounts.
import {wizardFixture} from './wizard-flow-smoke.mjs'
import {reviewPicks,reviewChoices} from './wizard-picks-review.mjs'
import {wizardReview,wizardScenes} from './wizard-review.mjs'
import {cases} from './visual-cases.mjs'
import {bundleId,sha256} from '../parity/captures.mjs'
import {filterEvents} from './chronicle-smoke.mjs'
import {referenceFor} from '../parity/registry.mjs'
import fs from 'node:fs'
import path from 'node:path'
import http from 'node:http'
import {createRequire} from 'node:module'
import {fileURLToPath,pathToFileURL} from 'node:url'
import {normalScene} from './normal-smoke.mjs'
import {characterStates} from './character-states.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {configureSpellComponents} from './spell-components-smoke.mjs'
import {reviewCharacter,swipeFrames,openSheetControl} from './review-scenes.mjs'

const root=path.join(path.dirname(fileURLToPath(import.meta.url)),'..')
if(!process.argv[2])throw Error('Provide the existing local Vue dist directory')
const option = key => process.argv.find(arg=>arg.startsWith('--'+key+'='))?.split('=').slice(1).join('=')
const source=[path.resolve(process.argv[2]),path.resolve(option('compose') || path.join(root,'shared/build/dist/wasmJs/productionExecutable'))]
const output=path.resolve(option('out') || path.join(root,'build/review'))
const selected=option('cases')?.split(',')
const selectedCase = key => !selected || selected.includes(key)
const formats = {phone:[390,915],fold:[690,820],tablet:[834,1100],desktop:[1440,980],large:[312,732]}
const sizes = (option('sizes') || 'phone,tablet,desktop').split(',').map(name => {
  if(!Object.hasOwn(formats,name))throw Error('Unknown size '+name)
  return formats[name]
})
const valid = [...cases.map(row=>row[0]),'states','swipe','wizard-flow','wizard-picks','wizard-origins','wizard-loadout','wizard-scores-shop','wizard-persona','red-build','red-spending','red-ready','v20-create']
for(const key of selected || [])if(!valid.includes(key))throw Error('Unknown scene '+key)
if((!selected || selected.includes('states')) && sizes.some(([width])=>![390,834,1440].includes(width)))
  throw Error('List recovery needs phone, tablet or desktop')
if(new Set(sizes).size!==sizes.length)throw Error('Repeated viewport')
const scenes = cases.filter(([key])=>selectedCase(key))
const mapsNeeded = scenes.some(([key])=>['texture3d','relief'].includes(key))
const contentTypes={'.js':'application/javascript','.css':'text/css','.html':'text/html','.json':'application/json',
  '.png':'image/png','.woff':'font/woff','.woff2':'font/woff2','.svg':'image/svg+xml','.webp':'image/webp',
  '.wasm':'application/wasm','.ttf':'font/ttf','.xml':'application/xml'}
const {chromium}=createRequire(import.meta.url)('playwright')
for(const dir of source)if(!fs.existsSync(path.join(dir,'index.html')))throw Error('Missing local bundle: '+dir)
fs.mkdirSync(output,{recursive:true})
const bundles=source.map(bundleId)
const samples=[]
const browser=await chromium.launch({executablePath:process.env.DND_TEST_CHROMIUM || undefined,
  args:['--enable-unsafe-swiftshader']})
try {
  const view=await browser.newPage()
  const thumbnail=Buffer.from(await view.evaluate(()=>{
    const canvas=document.createElement('canvas')
    canvas.width=560
    canvas.height=400
    const context=canvas.getContext('2d')
    for(let i=0;i<140;i++){
      const x=i%14,y=Math.floor(i/14)
      context.fillStyle=x>=2&&x<12&&y>=1&&y<8?'#68627a':'#28272f'
      context.fillRect(x*40,y*40,39,39)
    }
    context.fillStyle='#ffcb99'
    for(const [x,y] of [[3,6],[7,5],[6,3],[10,2]]){
      context.beginPath()
      context.arc(x*40+20,y*40+20,14,0,Math.PI*2)
      context.fill()
    }
    return canvas.toDataURL('image/png').split(',')[1]
  }),'base64')
  await view.close()
  for(const [client,dir] of source.entries()) {
    let api=fixtureApi(true,{thumbnail})
    const server=http.createServer((req,res)=>{
      if(req.url.startsWith('/api/'))return api.handle(req,res)
      const route=decodeURI(req.url.split('?')[0])
      const file=path.resolve(dir,'.'+(path.extname(route)?route:'/index.html'))
      if (!file.startsWith(dir+path.sep) || !fs.existsSync(file) || !fs.statSync(file).isFile())
        return res.writeHead(404).end()
      res.setHeader('content-type',contentTypes[path.extname(file)]||'application/octet-stream')
      fs.createReadStream(file).pipe(res)
    })
    await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve))
    const origin='http://127.0.0.1:'+server.address().port
    try {
      for(const [width,height] of sizes) {
        const scale = width===312 ? 1.25 : 1
        const save=async(page,key,title,warnings)=>{
          if (client===0 && key==='wizard') {
            const retry=page.getByRole('alert').filter({hasText:'Повторить загрузку'})
            if (await retry.first().isVisible()) warnings.push('Vue wizard: bootstrap error')
          }
          const {width,height}=page.viewportSize()
          const file=['vue','compose'][client]+'-'+key+'-'+width+'.png'
          const buffer=await page.screenshot({path:path.join(output,file),scale:"css"})
          samples.push({key,reference:referenceFor(key),title,width,height,scale,client,file,bundle:bundles[client],imageHash:sha256(buffer),warnings:[...new Set(warnings)],image:buffer.toString('base64')})
        }
        let warnings=[]
        async function openPage() {
          const page=await browser.newPage({locale:'ru-RU',viewport:{width,height},deviceScaleFactor:scale,serviceWorkers:'block'})
          await page.route('**/*',r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort())
          page.on('pageerror',err=>warnings.push(err.message.slice(0,120)))
          page.on('response',response=>{
            const {pathname}=new URL(response.url())
            if(response.status()>=400 && !pathname.endsWith('favicon.ico'))warnings.push(response.status()+' '+pathname)
          })
          return page
        }
        const sharedPage=await openPage()
        let wizardPage
        try {
          // A single catalogue per browser context. Vue can reuse the first
          // model list when navigating from one editor sample to another.
          if(selected?.some(key=>key==='wizard-origins'||key==='wizard-loadout'||key==='wizard-scores-shop'||key==='wizard-persona') && width===sizes[0][0]){
            const {originFixtures,reviewOrigins}=await import('./wizard-origins-review.mjs')
            for(const profile of originFixtures()){
              api=fixtureApi(true,{thumbnail,configure:profile.configure})
              warnings=[]
              const page=await openPage()
              try{
                await page.setViewportSize({width:390,height:915})
                await reviewOrigins(page,origin,client,(p,key,title)=>save(p,key,title,warnings),profile,sizes,selected)
                if(api.requests.some(r=>/^(PUT|POST|PATCH|DELETE) \/chars?\b/.test(r)))throw Error('Profile review mutated character')
              }finally{await page.close()}
            }
          }
          if(selected?.includes('wizard-picks') && width===sizes[0][0]){
            let items
            api=fixtureApi(true,{thumbnail,configure:data=>{reviewChoices(data);items=data.items}})
            warnings=[]
            const page=await openPage()
            try {
              await page.setViewportSize({width:390,height:915})
              await reviewPicks(page,origin,client,(p,key,title)=>save(p,key,title,warnings),items,sizes)
              if(api.requests.some(r=>/^(PUT|POST|PATCH|DELETE) \/chars?\b/.test(r)))throw Error('Wizard review mutated character')
            }finally{await page.close()}
          }
          if(selected?.includes('v20-create') && width===sizes[0][0]){
            const {reviewV20}=await import('./v20-review.mjs')
            api=fixtureApi(true,{thumbnail})
            warnings=[]
            const page=await openPage()
            try {
              await reviewV20(page,origin,client,(p,key,title)=>save(p,key,title,warnings),sizes)
              if(api.requests.some(r=>/^(PUT|POST|PATCH|DELETE) \/chars?\b/.test(r)))throw Error('V20 review changed character')
            }finally{await page.close()}
          }
          if(selected?.some(key=>key==='red-spending'||key==='red-ready') && width===sizes[0][0]){
            const {reviewRedDraft,redShopTypes}=await import('./red-build-review.mjs')
            api=fixtureApi(true,{thumbnail,configure:redShopTypes})
            warnings=[]
            const page=await openPage()
            try {
              await page.setViewportSize({width:390,height:915})
              await reviewRedDraft(page,origin,client,(p,key,title)=>save(p,key,title,warnings),sizes,selected)
              if(api.requests.some(r=>/^(PUT|POST|PATCH|DELETE) \/chars?\b/.test(r)))throw Error('RED review changed character')
            }finally{await page.close()}
          }
          if(selected?.includes('red-build') && width===sizes[0][0]){
            const {reviewRedBuild}=await import('./red-build-review.mjs')
            api=fixtureApi(true,{thumbnail})
            warnings=[]
            const page=await openPage()
            try {
              await page.setViewportSize({width:390,height:915})
              await reviewRedBuild(page,origin,client,(p,key,title)=>save(p,key,title,warnings),sizes)
              if(api.requests.some(r=>/^(PUT|POST|PATCH|DELETE) \/chars?\b/.test(r)))throw Error('RED review changed character')
            }finally{await page.close()}
          }
          if(selected?.includes('wizard-flow') && width===390){
            for(const red of [false,true]){
              api=fixtureApi(true,{thumbnail,configure:wizardFixture})
              warnings=[]
              const page=await openPage()
              try{
                await wizardReview(page,origin,client,red,(p,key,title)=>save(p,key,title,warnings),api.requests)
              }finally{await page.close()}
            }
          }
          const maps=mapsNeeded ? await normalScene(sharedPage,origin+'/') : null
          for(const [key,title,route] of scenes) {
            // The wizard can show a bootstrap error after a session scene in a shared context.
            if(key==='wizard') wizardPage=await openPage()
            // This scene adds a material to the same record as "rich".
            const page=key==='wizard'?wizardPage:key==='spell-components'?await openPage():sharedPage
            api=fixtureApi(true,{thumbnail,configure:key==='spell-components'?configureSpellComponents:
              selected || key.startsWith("pick-") ? reviewCharacter : undefined,
              chronicle:key==='session-events'?filterEvents():[]})
            warnings=[]
            const scene=key==='relief'?maps:null
            const editor=key==='texture3d'||key==='relief'
            const target=client && key==='personality' ? route+'?tab=personality'
              : client && key==='resources' ? route+'?tab=abilities'
              : !client && key==='sheet-combat' ? 'char/hero?tab=basic-actions'
              : editor&&!client?'maps/editor?id='+route.split('/').pop():route
            await page.goto(origin+(client?'/#/':'/')+target)
            if(selected && client)await page.reload()
            if(client)await page.waitForSelector('canvas',{timeout:14000})
            await page.waitForTimeout(selected ? 2300 : key==='home'||key==='session'?1900:1300)
            if(client && key==='ports' && !api.requests.includes('GET /sessions/table/world'))
              throw Error('Session did not open the requested location on return at '+width)
            if(!client && (key==='personality' || key==='resources')) {
              const name=key==='personality'?'Личность':'Способности'
              await page.getByRole('button',{name,exact:true}).filter({visible:true}).first().click({timeout:5000})
              await page.waitForTimeout(1000)
            }
            const actor=route.match(/^char\/(hero|portrait|rested)(?:\?|$)/)?.[1]
            if(selected && actor){
              if(!api.requests.includes('GET /char/'+actor))throw Error('Missing character on '+target+' in '+client)
              const current=new URL(page.url())
              const address=client?new URL(current.hash.slice(1),origin):current
              const expected=key==='personality'?'personality':key==='resources'?'abilities':new URL(target,origin).searchParams.get('tab')
              if(address.pathname!=='/char/'+actor || (expected && address.searchParams.get('tab')!==expected))
                throw Error('Unexpected sheet route for '+key+' at '+width+': '+address.pathname+address.search)
              if(key==='notes' && !api.requests.includes('GET /char/'+actor+'/journal'))
                throw Error('Journal did not load at '+width+' in '+client)
            }
            if(key==='blocks') {
              if(client) {
                const controls=width===390?[[141,260],[208,316]]:width===834?[[255,213],[268,417]]:[[612,210],[609,417]]
                for(const [x,y] of controls) {
                  await page.mouse.dblclick(x,y,{delay:55})
                  await page.waitForTimeout(1400)
                }
              } else {
                for(const label of ['Архив','Встреча в гавани']) {
                  await page.getByText(label,{exact:true}).first().dblclick({delay:55,timeout:5000})
                  await page.waitForTimeout(1400)
                }
              }
              if(!api.requests.includes('GET /sessions/table/scenes/11/block-graph'))
                throw Error('Could not open scene blocks at '+width+' in '+client)
            }
            if(editor) {
              await page.waitForTimeout(3000)
              const seen=scene?scene.seen.size:api.requests.filter(row=>row.startsWith('GET /maps/models/')&&row.endsWith('/lod')).length
              if(seen<2)throw Error('Missing 3D models at '+width+' in '+client+' '+key)
            }
            await openSheetControl(page,key,client)
            await save(page,key,title,warnings)
            if(key==='spell-components')await page.close()
          }
          await maps?.close()
          if(selected?.includes('swipe')) {
            const page=sharedPage
            api=fixtureApi(true,{thumbnail,configure:reviewCharacter})
            warnings=[]
            await page.goto(origin+(client?'/#/':'/')+'char/hero')
            await page.reload()
            if(client)await page.waitForSelector('canvas')
            await page.waitForTimeout(2200)
            await swipeFrames(page,save,warnings)
          }
          if(selectedCase('states')) {
            api=fixtureApi(true,{thumbnail})
            await characterStates({browser,origin,client,width,height,save})
          }
        }finally{await wizardPage?.close();await sharedPage.close()}
      }
    }finally{server.closeAllConnections();server.close()}
  }
  await writeReport()
}finally{await browser.close()}

async function writeReport(){
  if(source.some((dir,index)=>bundleId(dir)!==bundles[index]))throw Error('Bundle changed during capture')
  if(selected?.includes('wizard-flow')){
    for(const key of Object.keys(wizardScenes)) for(const width of [390,834,1440]){
      if(!samples.some(r=>r.key===key&&r.width===width))throw Error('Missing wizard stage '+key+' '+width)
    }
  }
  for(const row of samples) {
    if(samples.filter(other=>other.key===row.key && other.width===row.width).length!==2)
      throw Error('Unpaired capture '+row.key)
  }
  const template=fs.readFileSync(path.join(root,'scripts/testdata/review.html'),'utf8')
  const data=JSON.stringify(samples).replaceAll('<','\\u003c')
  fs.writeFileSync(path.join(output,'review.html'),template.replace('/*DATA*/',()=>data))
  fs.writeFileSync(path.join(output,'results.json'),JSON.stringify(samples.map(({image,...row})=>row),null,2))
  console.log('Captured',samples.length,'screens. Screens with diagnostic messages:',samples.filter(r=>r.warnings.length).length)
  if(!selected)return
  // Exercise the standalone viewer and collect its own pixel measurements.
  const viewer=await browser.newPage()
  await viewer.goto(pathToFileURL(path.join(output,'review.html')).href)
  const metrics=await viewer.evaluate(async()=>{
    const result=[]
    const compare=document.getElementById('compare')
    compare.click()
    for(const button of document.querySelectorAll('#views button')){
      button.click()
      const size=document.getElementById('size')
      for(const option of size.options){
        size.value=option.value
        size.dispatchEvent(new Event('change'))
        const start=performance.now()
        while(!document.getElementById('delta').dataset.mean){
          if(performance.now()-start>5000)throw Error('Missing difference map: '+button.dataset.key)
          await new Promise(resolve=>requestAnimationFrame(resolve))
        }
        result.push({scene:button.dataset.key,width:Number(size.value),
          mean:Number(document.getElementById('delta').dataset.mean)})
      }
    }
    return result
  })
  fs.writeFileSync(path.join(output,'differences.json'),JSON.stringify(metrics,null,2))
  await viewer.close()
}
