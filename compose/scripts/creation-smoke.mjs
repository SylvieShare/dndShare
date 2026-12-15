import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'

const image = fileURLToPath(new URL('../../frontend/public/brand-mark.webp', import.meta.url))

/** Runs only against a synthetic account. Do not send images to the production API. */
export async function creationSmoke(page, url, requests) {
  assert.equal(new URL(url).hostname, '127.0.0.1')
  await page.setViewportSize({width:390,height:915})
  await page.goto(url + '#/chars/new')
  await page.waitForTimeout(1000)
  await page.evaluate(() => new Promise((resolve,reject) => {
    const db = indexedDB.open('dndshare-compose',1)
    db.onerror = () => reject(db.error)
    db.onsuccess = () => {
      const tx = db.result.transaction('records','readwrite')
      tx.objectStore('records').put(JSON.stringify({
        version:'2014',editionId:1,step:5,name:'Астра',selected:{race:50,charClass:51,background:52},
        assignments:{STR:0,DEX:1,CON:2,INT:3,WIS:4,CHA:5}
      }),'account:7:wizard:1')
      tx.oncomplete = () => { db.result.close(); resolve() }
      tx.onerror = () => reject(tx.error)
    }
  }))
  const reload = async () => {
    await page.reload()
    await page.waitForSelector('canvas')
    await page.waitForTimeout(1900)
  }
  await reload()
  const before = requests.length
  await page.mouse.click(222,879)
  await page.waitForURL(url + '#/chars/preview',{timeout:5000})
  await page.waitForTimeout(800)
  assert.ok(!requests.slice(before).some(row=>!row.startsWith('GET ') || row.includes('/char/preview')))
  await page.mouse.click(23,40)
  await page.waitForURL(url + '#/chars/new',{timeout:5000})
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url + '#/char/hero')
  await reload()
  await page.mouse.click(928,109)
  await page.waitForTimeout(500)
  await page.mouse.click(644,350)
  await page.waitForTimeout(540)
  const picking = page.waitForEvent('filechooser',{timeout:5000})
  await page.mouse.click(583,494)
  await (await picking).setFiles(image)
  await page.waitForTimeout(800)
  const uploaded = page.waitForResponse(r => r.url() === url+'api/storage/images' && r.request().method()==='POST',{timeout:8000})
  const patched = page.waitForResponse(r=>r.url()===url+'api/char/hero/data' && r.request().method()==='PATCH',{timeout:10000})
  await page.mouse.click(923,740)
  const file = await (await uploaded).json()
  assert.equal(file.width,Math.round(file.height*.8))
  const changes = (await patched).request().postDataJSON().patches
  assert.ok(changes.some(p=>p.path.join('.')==='values.ava' && p.value.upload_id===file.upload_id))
  assert.ok(!requests.includes('POST /chars'))
}
