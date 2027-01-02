import assert from 'node:assert/strict'
import {once} from 'node:events'
import http from 'node:http'
import {mkdirSync} from 'node:fs'
import {join,resolve} from 'node:path'
import {fileURLToPath} from 'node:url'
import {fixtureApi} from './fixture-api.mjs'
import {fixtureServer} from './fixture-server.mjs'
import {databaseBrowser} from './postgres-session.mjs'
import {browserHost} from '../../scripts/release/browser-host.mjs'

const option = key => process.argv.find(arg=>arg.startsWith(key+'='))?.slice(key.length+1)
const site = option('--site')
const output = option('--output')
const serve = process.argv.includes('--serve')
assert.ok(serve || output && (site || process.argv.includes('--dev')))
if(output)mkdirSync(output,{recursive:true})

const edition=status=>[{sourceVersionId:2,status}]
const classes=[
  {id:4016,typeId:9,name:'Бард 2014',compatibility:edition('legacy'),contentSources:[{id:1,name:'Книга 2014'}]},
  {id:6629,typeId:9,name:'Бард 2024',compatibility:edition('native'),contentSources:[{id:2,name:'Книга 2024'}]},
]

function referenceFixture(allowLegacy){
  const fixture=fixtureApi(true,{configure({types,items,hero,user,context}){
    user.roles=[]
    Object.assign(context,{sourceVersionId:2,version:'2024'})
    Object.assign(hero,{sourceVersionId:2,sourceVersion:'2024'})
    hero.data.settings={contentSources:{mode:'selected',ids:[2],allowLegacy}}
    hero.data.values.spells.tabs[0].spells=[]
    for(const item of items)item.compatibility=edition('native')
    items.push(...classes)
    types.find(type=>type.id===5).fields=[
      {key:'classes',name:'Классы',type:'object_array',filter:true,filter_path:'classes.id',filter_item_type:9},
    ]
  }})
  const handle=fixture.handle
  fixture.handle=(req,res)=>{
    const {pathname,searchParams}=new URL(req.url,'http://127.0.0.1')
    if(pathname==='/api/handbook/sync'){
      res.writeHead(503,{'Content-Type':'application/json'}).end('{}')
    }else if(pathname==='/api/items' && searchParams.get('typeId')==='9'){
      const items=searchParams.get('allowLegacy')==='true'?classes:classes.slice(1)
      res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify({items}))
    }else return handle(req,res)
  }
  return fixture
}

async function check(allowLegacy,host){
  const fixture=referenceFixture(allowLegacy)
  const server=host?http.createServer((req,res)=>{
    if(req.url.startsWith('/api/'))return fixture.handle(req,res)
    host.serve(req,res,'standalone','dndshare.ru')
  }):fixtureServer(fixture)
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  let browser
  try{
    const launch=await databaseBrowser(origin,'catalogue-reference-filters')
    browser=launch.browser
    const context=await launch.newContext()
    const page=await context.newPage()
    const errors=[]
    page.on('pageerror',error=>errors.push(error.message))
    const button=name=>page.getByRole('button',{name})
    const chip=name=>page.getByRole('checkbox',{name,exact:true})
    async function tap(locator) {
      await locator.waitFor({timeout:10000})
      const box=await locator.boundingBox()
      assert.ok(box)
      await page.mouse.click(box.x+box.width/2,box.y+box.height/2)
    }
    await page.goto(origin+(site?'':'/#')+'/char/hero?tab=spells')
    await page.waitForSelector('canvas')
    await page.mouse.move(165,657)
    await page.mouse.wheel(0,4200)
    await tap(button(/Найти заклинание/))
    const optionResponse=()=>page.waitForResponse(r=>r.url().startsWith(origin+'/api/items?') &&
      new URL(r.url()).searchParams.get('typeId')==='9' && r.ok(),{timeout:10000})
    function checkScope(response) {
      const query=new URL(response.url()).searchParams
      assert.equal(query.get('sourceVersionId'),'2')
      assert.equal(query.get('allowLegacy'),allowLegacy?'true':null)
      assert.equal(query.has('contentSourceIds'),false)
    }
    const options=optionResponse()
    await chip('Фильтры').click({timeout:10000,force:true})
    checkScope(await options)
    await chip('Бард 2024').waitFor()
    assert.equal(await chip('Бард 2014').count(),allowLegacy?1:0)
    const chosen=classes[allowLegacy?0:1]
    await page.screenshot({path:join(output,allowLegacy?'legacy-options.png':'current-options.png')})
    await chip(chosen.name).click({timeout:10000,force:true})
    await chip(chosen.name).and(page.locator('[aria-selected="true"]')).waitFor({timeout:8000})
    const filtered=page.waitForResponse(r=>{
      if(!r.url().startsWith(origin+'/api/items?') || !r.ok())return false
      const args=new URL(r.url()).searchParams
      return args.get('typeId')==='5' && JSON.parse(args.get('filters')??'{}')['classes.id']?.includes(chosen.id)
    },{timeout:10000})
    await button('Применить').click({timeout:10000,force:true})
    const result=new URL((await filtered).url()).searchParams
    assert.equal(result.get('contentSourceIds'),'2')
    assert.equal(result.get('allowLegacy'),allowLegacy?'true':null)
    await page.getByRole('checkbox',{name:new RegExp('Классы · '+chosen.name)}).waitFor()
    assert.ok(!fixture.requests.includes('PATCH /char/hero/data'))
    assert.deepEqual(errors,[])
    console.log('Verified class filter choices and publication scope, allowLegacy='+allowLegacy)
  }finally{
    await browser?.close()
    server.closeAllConnections()
    server.close()
  }
}

if(serve){
  const server=fixtureServer(referenceFixture(true))
  server.listen(18645,'127.0.0.1')
  await once(server,'listening')
  console.log('Catalogue reference fixture at http://127.0.0.1:18645',process.pid)
}else{
  const host=site?await browserHost(fileURLToPath(new URL('../..',import.meta.url)),resolve(site),120,{standalone:true}):null
  try{
    await check(false,host)
    await check(true,host)
  }finally{
    await host?.close()
  }
}
