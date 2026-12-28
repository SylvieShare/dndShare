import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'

export async function formulaSmoke(page,url,capture,requests,id=117) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  const tap=async(x,y)=>{await page.mouse.click(x,y);await page.waitForTimeout(500)}
  await page.goto(url+'#/handbook/objects/8')
  await page.reload()
  await page.waitForSelector("canvas")
  await page.waitForTimeout(1900)
  await tap(346,94)
  await tap(114,580)
  await page.keyboard.type('Test',{delay:30})
  await tap(105,775)
  await page.keyboard.type('Record ',{delay:30})
  await tap(346,674)
  await tap(123,162)
  await page.keyboard.type('max(1, casting_mod)',{delay:35})
  await capture('formula-new')
  await tap(330,882)
  await capture('formula-edit')
  await tap(120,809)
  await tap(329,882)
  await capture('formula-confirm',700)
  const sent=page.waitForResponse(r=>creationResponse(r,url),{timeout:8500})
  await tap(320,883)
  const result=await sent
  assert.ok(result.ok())
  const rich=result.request().postDataJSON()
  assert.ok(rich.data.desc.includes('data-rich-node="calculation"'))
  const payload=rich.data.desc.match(/data-rich-payload="([^"]+)"/)[1]
  assert.equal(JSON.parse(decodeURIComponent(payload)).formula,'max(1, casting_mod)')
  await page.waitForURL(url+'#/handbook/objects/8?item='+id+'&sourceVersionId=1',{timeout:5500})
  await capture('formula-saved')
  assert.ok(!requests.some(r=>r.endsWith('make-base')))
}
