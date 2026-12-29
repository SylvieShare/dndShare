import {test} from 'node:test'
import assert from 'node:assert/strict'
import {publicRequest,inspectShell} from './preview-check.mjs'

test('guest checks cannot write or follow unrelated origins',()=>{
  const domain='https://new.dndshare.ru'
  assert.equal(publicRequest('GET',domain+'/rules'),true)
  for(const method of ['POST','PATCH','DELETE','PUT'])assert.equal(publicRequest(method,domain+'/api'),false)
  for(const url of ['http://new.dndshare.ru','https://new.dndshare.ru.invalid','https://a@new.dndshare.ru',
    'https://storage.yandexcloud.net/private','https://storage.yandexcloud.net/dndshare/system-item-media/v1/a?token=x'])
    assert.equal(publicRequest('GET',url),false)
  assert.equal(publicRequest('GET','https://storage.yandexcloud.net/dndshare/system-item-media/v1/a.webp'),true)
})

test('offline shell requires this version and excludes API data',()=>{
  const bundle='static/compose-'+'0'.repeat(24)
  const paths=['/index.html','/'+bundle+'/sheet.wasm','/'+bundle+'/start.js']
  assert.equal(inspectShell(paths,bundle),3)
  for(const extra of ['/api/char/abc','/static/other/main.js'])assert.throws(()=>inspectShell([...paths,extra],bundle))
  for(const missing of paths)assert.throws(()=>inspectShell(paths.filter(p=>p!==missing),bundle))
})
