import assert from 'node:assert/strict'
import {once} from 'node:events'
import http from 'node:http'
import {mkdirSync} from 'node:fs'
import {join,resolve} from 'node:path'
import {fileURLToPath} from 'node:url'
import {browserHost} from '../../scripts/release/browser-host.mjs'
import {fixtureServer} from './fixture-server.mjs'
import {mapAssetFixture} from './map-asset-fixture.mjs'
import {waitForBlue} from './map-frame-check.mjs'
import {databaseBrowser} from './postgres-session.mjs'
import {profileRecords} from './profile-boundary-smoke.mjs'

const value = key => process.argv.find(arg=>arg.startsWith(key+'='))?.slice(key.length+1)
const site = value('--site')
const output = value('--output')
assert.ok(output && (site || process.argv.includes('--dev')),
  'Use --output=<directory> with --dev or --site=<staged run directory>')
mkdirSync(output,{recursive:true})
const fixture = mapAssetFixture({fogged:true})
fixture.publish()
const authPath = '/api/user/checkAuth'
const mapPath = '/api/public/sessions/DEMO/map'
const held = Promise.withResolvers()
const handler = {async handle(req,res) {
  if(req.url===authPath)await held.promise
  if(!res.destroyed)return fixture.api.handle(req,res)
}}
let host,browser
const server = site ? http.createServer((req,res)=>{
  if(req.url.startsWith('/api/'))return handler.handle(req,res)
  host.serve(req,res,'standalone','dndshare.ru')
}) : fixtureServer(handler,{spaEntries:['/map-screen/DEMO','/handbook']})
try {
  if(site)host=await browserHost(fileURLToPath(new URL('../..',import.meta.url)),resolve(site),120,{standalone:true})
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const origin='http://127.0.0.1:'+server.address().port
  const route=path=>origin+path
  const launch=await databaseBrowser(origin,'map-display-account')
  browser=launch.browser
  const context=await launch.newContext()
  const screen=await context.newPage()
  const errors=[]
  screen.on('pageerror',error=>errors.push(error.message))
  const get=(page,path)=>page.waitForResponse(r=>r.url()===origin+path&&r.ok(),{timeout:14000})
  let firstFrame
  const checkFrame=async name=>{
    await waitForBlue(screen)
    assert.deepEqual(fixture.assetHits,[fixture.publicNewer],'Visible GLB must be loaded once')
    assert.deepEqual(fixture.decalHits,[fixture.shownDecal],'Visible decal must be loaded once')
    assert.equal(fixture.api.requests.filter(row=>row==='GET '+fixture.publicPath.slice(4)).length,1)
    const frame=await screen.screenshot({path:join(output,name+'.png')})
    if(firstFrame)assert.ok(frame.equals(firstFrame),name+' changed the visible frame')
    else firstFrame=frame
  }

  await Promise.all([
    screen.waitForRequest(origin+authPath,{timeout:14000}),
    screen.goto(route('/map-screen/DEMO'),{waitUntil:'domcontentloaded'}),
  ])
  await screen.waitForSelector('canvas')
  await checkFrame('before-account')
  const auth=get(screen,authPath)
  const sources=get(screen,'/api/sources')
  held.resolve()
  const {user}=await (await auth).json()
  await sources
  assert.equal((await profileRecords(screen)).profile.user.id,user.id)
  await get(screen,mapPath)
  await checkFrame('after-account')

  // A second app tab commits a different profile through the usual sign-in restore.
  const peer=await context.newPage()
  peer.on('pageerror',error=>errors.push(error.message))
  const other={...user,id:9,login:'Другой игрок',roles:[]}
  await peer.route(origin+authPath,r=>r.fulfill({json:{auth:true,user:other}}))
  const noticed=get(screen,'/api/sources')
  await peer.goto(route('/handbook'),{waitUntil:'domcontentloaded'})
  await noticed
  assert.equal((await profileRecords(peer)).profile.user.id,other.id)
  assert.equal(screen.url(),route('/map-screen/DEMO'))
  const refreshed=get(screen,mapPath)
  await peer.close()
  await screen.bringToFront()
  await refreshed
  await checkFrame('after-profile-change')
  assert.deepEqual(errors,[])
  console.log('The public map kept its frame and fetched each visible asset once through initial sign-in and a profile change')
} finally {
  held.resolve()
  await browser?.close()
  server.closeAllConnections()
  server.close()
  await host?.close()
}
