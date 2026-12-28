import {creationResponse} from './creation-requests.mjs'
import assert from 'node:assert/strict'

// Input coordinates use the 390 x 915 phone layout and an isolated local record.
export async function structureSmoke(page,url,capture,requests) {
  assert.equal(new URL(url).hostname,'127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url+'#/handbook/objects/8')
  await page.reload()
  await page.waitForSelector('canvas')
  await page.waitForTimeout(1700)
  async function tap(x,y) {
    await page.mouse.click(x,y,{delay:65})
    await page.waitForTimeout(480)
  }
  const first=requests.length
  await tap(346,94)
  await tap(114,580)
  await page.keyboard.type('Logbook',{delay:30})
  await tap(353,632)
  await tap(211,606)
  await tap(63,712)
  await tap(312,568)
  await tap(111,744)
  await page.keyboard.insertText('Время')
  await page.waitForTimeout(580)
  await tap(312,883)
  await capture('structure-cell')
  await tap(255,539)
  await capture('structure-merge')
  await tap(151,417)
  await capture('structure-combined')
  await tap(334,885)
  await capture('structure-blocks')
  await tap(318,885)
  assert.ok(requests.slice(first).every(call=>call.startsWith('GET ')))
  const creation=page.waitForResponse(r=>creationResponse(r,url),{timeout:8400})
  await tap(316,882)
  const response=await creation
  assert.ok(response.ok())
  const created=response.request().postDataJSON()
  assert.equal(created.name,'Logbook')
  assert.equal(created.data.desc,'<table><thead><tr><th colspan="2">Время</th></tr></thead><tbody><tr><td></td><td></td></tr></tbody></table>')
  await capture('structure-created')
  await page.goto(url+'#/handbook/objects?type=5&item=151')
  await capture('structure-spell',1350)
  assert.equal(requests.slice(first).filter(row=>!row.startsWith('GET ')).length,1)
}
