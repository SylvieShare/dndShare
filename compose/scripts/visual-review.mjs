// Usage from compose: node scripts/visual-review.mjs <built Vue dist directory>
// Both applications run on loopback with isolated, identical synthetic accounts.
import fs from 'node:fs'
import path from 'node:path'
import http from 'node:http'
import {createRequire} from 'node:module'
import {fileURLToPath,pathToFileURL} from 'node:url'
import {normalScene} from './normal-smoke.mjs'
import {characterStates} from './character-states.mjs'
import {fixtureApi} from './fixture-api.mjs'
import {reviewCharacter,swipeFrames} from './review-scenes.mjs'

const root=path.join(path.dirname(fileURLToPath(import.meta.url)),'..')
if(!process.argv[2])throw Error('Provide the existing local Vue dist directory')
const option = key => process.argv.find(arg=>arg.startsWith('--'+key+'='))?.split('=').slice(1).join('=')
const source=[path.resolve(process.argv[2]),path.resolve(option('compose') || path.join(root,'shared/build/dist/wasmJs/productionExecutable'))]
const output=path.resolve(option('out') || path.join(root,'build/review'))
const selected=option('cases')?.split(',')
const selectedCase = key => !selected || selected.includes(key)
const cases=[
  ['home','Стартовый экран',''],['heroes','Персонажи','chars'],['sheet','Лист D&D','char/hero'],
  ['index','Справочник','handbook'],['maps','Карты','maps'],['session','Мастер','sessions/table'],
  ['blocks','Блоки сцены','sessions/table'],['account','Аккаунт','account'],['admin','Администрирование','admin'],
  ['wizard','Создание','chars/new'],['v20','Vampire V20','char/night'],
  ['print','Печать D&D','char/hero/print'],['rich','Описание','handbook/objects?type=5&item=151'],
  ['ports','Локации','sessions/table?view=locations&location=41'],
  ['contact','NPC','sessions/table?view=npcs&npc=53'],['goal','Задания','sessions/table?view=quests&quest=61'],
  ['letter','Материалы','sessions/table?view=materials&material=22'],
  ['personality','Личность','char/portrait'],
  ['resources','Способности и ресурсы','char/rested'],
  ['texture3d','3D · текстуры','maps/editor/materials'],['relief','3D · рельеф','maps/editor/relief'],
  ['broadcast','Письмо','screen/DEMO'],['combat','Экран боя','screen/SHOW'],
  ['sessions','Сессии','sessions'],['rules','Правила','rules'],['dict','Словари','handbook/dictionary'],
  ['abilities','Способности','char/hero?tab=abilities'],['inventory','Инвентарь','char/hero?tab=inventory'],
  ['magic','Магия','char/hero?tab=spells'],['attacks','Атаки','char/hero?tab=weapons'],
  ['notes','Дневник','char/hero?tab=journal'],['actions','Памятка','char/hero?tab=basic-actions'],
  ['sheet-combat','Бой персонажа','char/hero?tab=combat'],
  ['red','Cyberpunk RED','char/runner'],
]
const formats = {phone:[390,915],fold:[690,820],tablet:[834,1100],desktop:[1440,980],large:[312,732]}
const sizes = (option('sizes') || 'phone,tablet,desktop').split(',').map(name => {
  if(!Object.hasOwn(formats,name))throw Error('Unknown size '+name)
  return formats[name]
})
const valid = [...cases.map(row=>row[0]),'states','swipe']
for(const key of selected || [])if(!valid.includes(key))throw Error('Unknown scene '+key)
if(selected?.includes('swipe') && sizes.some(([width])=>width>=600))throw Error('Swipe requires phone or large')
if((!selected || selected.includes('states')) && sizes.some(([width])=>![390,834,1440].includes(width)))
  throw Error('List recovery needs phone, tablet or desktop')
if(new Set(sizes).size!==sizes.length)throw Error('Repeated viewport')
const scenes = cases.filter(([key])=>selectedCase(key))
const mapsNeeded = scenes.some(([key])=>['texture3d','relief'].includes(key))
const contentTypes={'.js':'application/javascript','.css':'text/css','.html':'text/html','.json':'application/json',
  '.png':'image/png','.woff':'font/woff','.woff2':'font/woff2','.svg':'image/svg+xml','.webp':'image/webp',
  '.wasm':'application/wasm','.ttf':'font/ttf','.xml':'application/xml'}
const {chromium}=createRequire(path.join(root,'../frontend/package.json'))('playwright')
for(const dir of source)if(!fs.existsSync(path.join(dir,'index.html')))throw Error('Missing local bundle: '+dir)
fs.mkdirSync(output,{recursive:true})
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
          const file=['vue','compose'][client]+'-'+key+'-'+width+'.png'
          const buffer=await page.screenshot({path:path.join(output,file),scale:"css"})
          samples.push({key,title,width,height,scale,client,file,warnings:[...new Set(warnings)],image:buffer.toString('base64')})
        }
        const page=await browser.newPage({locale:'ru-RU',viewport:{width,height},deviceScaleFactor:scale,serviceWorkers:'block'})
        await page.route('**/*',r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort())
        let warnings=[]
        page.on('pageerror',err=>warnings.push(err.message.slice(0,120)))
        page.on('response',response=>{
          const {pathname}=new URL(response.url())
          if(response.status()>=400 && !pathname.endsWith('favicon.ico'))warnings.push(response.status()+' '+pathname)
        })
        try {
          // A single catalogue per browser context. Vue can reuse the first
          // model list when navigating from one editor sample to another.
          const maps=mapsNeeded ? await normalScene(page,origin+'/') : null
          for(const [key,title,route] of scenes) {
            api=fixtureApi(true,{thumbnail,configure:selected ? reviewCharacter : undefined})
            warnings=[]
            const scene=key==='relief'?maps:null
            const editor=key==='texture3d'||key==='relief'
            const target=editor&&!client?'maps/editor?id='+route.split('/').pop():route
            await page.goto(origin+(client?'/#/':'/')+target)
            if(selected && client)await page.reload()
            if(client)await page.waitForSelector('canvas',{timeout:14000})
            await page.waitForTimeout(selected ? 2300 : key==='home'||key==='session'?1900:1300)
            if(selected && ['sheet','attacks'].includes(key) && !api.requests.includes('GET /char/hero'))
              throw Error('Missing hero on '+target+' in '+client)
            if(client && key==='ports' && !api.requests.includes('GET /sessions/table/world'))
              throw Error('Session did not open the requested location on return at '+width)
            if(key==='personality') {
              if(client) {
                const [x,y]=width===390?[282,179]:width===834?[499,177]:[935,112]
                await page.mouse.click(x,y)
              } else await page.getByRole('button',{name:'Личность',exact:true}).filter({visible:true}).first().click({timeout:5000})
              await page.waitForTimeout(1000)
            }
            if(key==='resources') {
              if(client) {
                const [x,y]=width===390?[194,179]:width===834?[340,176]:[711,112]
                await page.mouse.click(x,y)
              } else {
                await page.getByRole('button',{name:'Способности',exact:true}).filter({visible:true}).first().click({timeout:5000})
              }
              await page.waitForTimeout(920)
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
            await save(page,key,title,warnings)
          }
          await maps?.close()
          if(selected?.includes('swipe')) {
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
        }finally{await page.close()}
      }
    }finally{server.closeAllConnections();server.close()}
  }
  await writeReport()
}finally{await browser.close()}

async function writeReport(){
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
