import {createsCharacter} from './wizard-requests.mjs'
import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'

const image = fileURLToPath(new URL('../shared/content/illustrations/brand_mark.webp', import.meta.url))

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
        version:'2014',editionId:1,step:5,name:'Астра',raceVariant:'retired',selected:{race:50,subrace:9001,charClass:51,background:52},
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
  // The retired branch must not reach a preview or survive the next restart.
  await page.waitForFunction(async () => {
    const draft = await new Promise((resolve,reject) => {
      const open = indexedDB.open('dndshare-compose',1)
      open.onerror = () => reject(open.error)
      open.onsuccess = () => {
        const db = open.result
        const request = db.transaction('records').objectStore('records').get('account:7:wizard:1')
        request.onsuccess = () => { db.close(); resolve(JSON.parse(request.result || '{}')) }
        request.onerror = () => { db.close(); reject(request.error) }
      }
    })
    return draft.name==='Астра' && draft.selected?.race===50 && draft.selected?.charClass===51 &&
      draft.selected?.background===52 && !draft.selected?.subrace && !draft.raceVariant && draft.assignments?.DEX===1
  },null,{timeout:8000})
  const before = requests.length
  await page.mouse.click(222,879)
  await page.waitForURL(url + '#/chars/preview',{timeout:5000})
  await page.waitForTimeout(800)
  assert.ok(!requests.slice(before).some(row=>!row.startsWith('GET ') || row.includes('/char/preview')))
  await page.mouse.click(23,40)
  await page.waitForURL(url + '#/chars/new',{timeout:5000})
  await page.setViewportSize({width:1440,height:980})
  await page.goto(url + '#/char/hero?tab=personality')
  await reload()
  await page.mouse.click(540,350)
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
  assert.ok(!requests.some(createsCharacter))
}
