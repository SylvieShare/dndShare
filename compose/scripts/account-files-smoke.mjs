import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'

export async function accountFilesSmoke(page,url,capture,requests){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const endpoint=url+'api/account/storage'
  const createdAt='2026-01-01T22:15:00Z'
  const files=[
    {id:1,source:'asset',name:'Карта верхнего города.webp',kind:'image',url:'/api/storage/images/9001',fileSize:1034,createdAt},
    {id:1,source:'music',name:'Ночной берег.ogg',kind:'music',fileSize:5242880,createdAt},
    {id:2,source:'asset',name:'Запись встречи у подножия старой башни и возвращение в город.webm',kind:'video',createdAt},
    {id:1,source:'svg',name:'Руна.svg',kind:'image',fileSize:0,createdAt:'invalid'},
  ]
  const summary={files,fileCount:4,usedBytes:5243914,unknownFileCount:1,breakdown:[
    {kind:'image',label:'Изображения',count:2,bytes:1034},
    {kind:'video',label:'Видео',count:1,bytes:0},
    {kind:'music',label:'Музыка',count:1,bytes:5242880},
  ]}
  const preview=readFileSync(new URL('../decals/rune.png',import.meta.url))
  let loads=0,images=0,last=0
  await page.route(url+'api/storage/images/9001',route=>{
    images++
    return route.fulfill({contentType:'image/png',body:preview})
  })
  await page.route(url+'api/storage/images/9002',route=>{
    last++
    return route.fulfill({contentType:'image/png',body:preview})
  })
  await page.route(endpoint,route=>{
    assert.equal(route.request().method(),'GET')
    loads++
    if(loads===1)return route.fulfill({status:503,json:{}})
    if(loads===5)return route.fulfill({status:403,json:{}})
    if(loads===3)return route.fulfill({json:{fileCount:0,usedBytes:0,unknownFileCount:0,files:[],breakdown:[]}})
    if(loads===4){
      const large=Array.from({length:31},(_,i)=>({id:i+1,source:'asset',kind:'image',name:'Портрет '+(i+1),fileSize:i===30?4096:0,
        url:i===30?'/api/storage/images/9002':null,createdAt}))
      return route.fulfill({json:{files:large,fileCount:31,usedBytes:4096,unknownFileCount:0,
        breakdown:[{kind:'image',label:'Изображения',count:31,bytes:4096}]}})
    }
    return route.fulfill({json:summary})
  })
  const tap=async(x,y)=>{await page.mouse.click(x,y,{delay:40});await page.waitForTimeout(500)}
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/account')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1900)
  assert.equal(loads,0)
  await tap(329,190)
  await capture('storage-retry')
  assert.equal(loads,1)
  await tap(310,292)
  await capture('storage-phone',1300)
  assert.equal(loads,2)
  assert.equal(images,1)
  await page.mouse.move(253,671)
  await page.mouse.wheel(0,800)
  await capture('storage-files',850)
  await page.mouse.wheel(0,-1200)
  await page.waitForTimeout(600)
  for(const [w,h] of [[320,740],[834,1100],[1440,940]]){
    await page.setViewportSize({width:w,height:h})
    await capture('storage-'+w,900)
  }
  assert.equal(loads,2)
  await page.setViewportSize({width:390,height:915})
  await page.waitForTimeout(800)
  await tap(341,614)
  await capture('storage-empty')
  assert.equal(loads,3)
  await tap(341,594)
  await capture('storage-large')
  assert.equal(loads,4)
  assert.equal(last,0)
  await page.mouse.move(155,711)
  await page.mouse.wheel(0,12500)
  await capture('storage-more',1000)
  assert.equal(last,0)
  await tap(96,539)
  await capture('storage-expanded')
  assert.equal(last,1)
  assert.equal(loads,4)
  await page.mouse.wheel(0,-12500)
  await page.waitForTimeout(1000)
  await tap(340,596)
  await capture('storage-denied')
  assert.equal(loads,5)
  assert.equal(last,1)
  assert.ok(!requests.some(r=>/^(DELETE|PUT|POST|PATCH) \/(account\/storage|storage\/)/.test(r)))
  console.log('Private storage: retry, refresh, empty and 31-file list, deferred preview, access denial')
}
