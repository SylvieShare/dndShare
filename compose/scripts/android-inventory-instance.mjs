import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const writes=[]
const api=fixtureApi(true,{
  configure(data) {
    data.types=[
      ...data.types.filter(row=>row.id!==2),
      {id:2,name:'Вещи',sourceId:1,fields:[],instanceFields:[
        {key:'length_ft',name:'Длина',type:'int',min:1,max:200,default:50,unit:'фт.',
          applies_when:{item_data_key:'measurement',value:'length'},
          unit_weight_data_key:'unit_weight',unit_cost_data_key:'unit_cost_copper'},
      ]},
    ]
    data.items.push({id:825,typeId:2,name:'Верёвка пеньковая',data:{
      measurement:'length',unit_weight:.2,unit_cost_copper:2,
    }})
    data.hero.data.values.items={equipped:[],sections:[{
      id:'bag',name:'Сумка',slots:{'rope:one':0},items:[{uid:'rope:one',item_id:825,count:3,
        params:{length_ft:50,custom:7},override:{opaque:'keep'}}],
    }]}
  },
  beforeSheetReceipt(key,receipt){
    if(key==='hero')writes.push(receipt.patches)
  },
})
await sheetFixture(api,'inventory-instance','inventory-instance','CatalogueInstanceTest')
assert.deepEqual(writes,[[{
  op:'set',path:['values','items','sections',{idField:'id',id:'bag'},'items',{idField:'uid',id:'rope:one'},'params'],
  value:{length_ft:30,custom:7},
}]])
console.log('Android verified the schema field changes and preserves the other instance parameters')
