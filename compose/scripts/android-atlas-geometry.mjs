import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const image=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAIAAAAuKetIAAAAZElEQVR4nO3PUQkAIBTAwFfHOAayuyH8OITBAtxm7fN1wwUNaEEDWtCAFjSgBQ1oQQNa0IAWNKAFDWhBA1rQgBY0oAUNaEEDWtCAFjSgBQ1oQQNa0IAWNKAFDWhBA1rQgBY8dgFbCpSmO+kZmQAAAABJRU5ErkJggg==','base64')
const map={id:'coast',revision:1,current:true,name:'Берег',imageId:711,imageUrl:'/api/storage/images/711',
  routes:[{id:'road',name:'Тропа',color:'#f6ba62',playerIds:[],points:[
    {id:'port',x:.24,y:.32,name:'Порт',note:'Прежняя запись'},
    {id:'tower',x:.76,y:.68,name:'Башня'},
  ]}]}
const api=fixtureApi(true,{configure(data){
  data.worlds.push(map)
  data.uploads.set(711,image)
  data.handbookScenario=(url,req,reply)=>{
    if(url.pathname!=='/api/atlas-geometry-peer')return false
    assert.equal(map.revision,1)
    Object.assign(map.routes[0].points[0],{x:.49,y:.48,note:'Записка второго окна'})
    map.revision=2
    reply({})
    return true
  }
}})
await sheetFixture(api,'atlas-geometry','atlas-geometry','AtlasGeometryTest')
assert.equal(map.revision,3)
const [point,tower]=map.routes[0].points
assert.ok(point.x>.24&&point.x<.49&&point.y>.32&&point.y<.48)
assert.equal(point.note,'Записка второго окна')
assert.deepEqual(tower,{id:'tower',x:.76,y:.68,name:'Башня'})
assert.equal(api.requests.filter(r=>r==='PATCH /sessions/table/global-maps/coast').length,2)
console.log('Android verified reviewed coordinates and the preserved note from a concurrent edit')
