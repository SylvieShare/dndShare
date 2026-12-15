import assert from 'node:assert/strict'

// Standalone fixture. Intercept both routes on loopback and verify the actual uploaded image.
export async function previewSmoke(page,url,capture){
  assert.equal(new URL(url).hostname,'127.0.0.1')
  const sig='f'.repeat(64)
  const map=await (await page.request.get(url+'api/maps/library')).json()
  const models=await (await page.request.get(url+'api/maps/models')).json()
  await page.route(url+'api/maps/library/preview-context',r=>r.fulfill({json:{signature:sig,models,document:map.document}}))
  const uploads=[]
  await page.route(url+'api/maps/library/preview?signature='+sig,r=>{
    const req=r.request()
    uploads.push([req.method(),req.headers()['content-type'],req.postDataBuffer()])
    return r.fulfill({json:{previewUrl:'/api/maps/library/preview?signature='+sig}})
  })
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/maps')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(2400)
  await page.mouse.click(95,685)
  await capture('new-map-preview',3000)
  assert.equal(uploads.length,0)
  const sent=page.waitForResponse(r=>r.request().method()==='POST'&&r.url()===url+'api/maps/library/preview?signature='+sig)
  await page.mouse.click(281,610)
  assert.equal((await sent).status(),200)
  assert.equal(uploads.length,1)
  const [method,type,image]=uploads[0]
  assert.equal(method,'POST')
  assert.equal(type,'image/webp')
  assert.equal(image.subarray(0,4).toString(),'RIFF')
  assert.equal(image.subarray(8,12).toString(),'WEBP')
  assert.ok(image.length<=1048576)
  const size=await page.evaluate(async data=>{
    const bitmap=await createImageBitmap(new Blob([Uint8Array.from(atob(data),c=>c.charCodeAt(0))],{type:'image/webp'}))
    try{return [bitmap.width,bitmap.height]}finally{bitmap.close()}
  },image.toString('base64'))
  assert.deepEqual(size,[800,500])
  console.log('Map preview WebP',size,image.length)
}
