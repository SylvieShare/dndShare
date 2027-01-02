import assert from 'node:assert/strict'
import {fixtureApi} from './fixture-api.mjs'
import {sheetFixture} from './android-sheet-fixture.mjs'

const stack={uid:'steel:one',item_id:826,count:5,params:{magic_bonus:1},override:{name:'Клинки разведчика'}}
const legacy={uid:'rune:one',item_id:827,count:1,params:{magic:{attuned:true,remaining:1},custom:9},
  override:{name:'Старый рунный клинок'}}
const compatibility=[{sourceVersionId:1,version:'2014',status:'native'}]
const writes=[]
const api=fixtureApi(true,{
  configure(data) {
    data.types=[...data.types.filter(row=>row.id!==1 && row.id!==19),
      {id:1,name:'Оружие',sourceId:1,fields:[]},{id:19,name:'Магические предметы',sourceId:1,fields:[]}]
    data.items.push(
      {id:826,typeId:1,name:'Клинок разведчика',data:{attacks:[{dice_id:'d8',count:1}]},compatibility},
      {id:827,typeId:19,name:'Рунный клинок',data:{weapon:{allowed_base_item_ids:[828]},attunement:'none'},compatibility},
      {id:828,typeId:1,name:'Именная рапира',data:{attacks:[{dice_id:'d8',count:1}]},compatibility},
    )
    data.hero.data.values={name:'Аделина',lvl:{level:1},hp:{current:21,max:29},
      items:{equipped:[],sections:[{id:'bag',name:'Сумка',slots:{[stack.uid]:0,[legacy.uid]:1},items:[stack,legacy]}]}}
  },
  beforeSheetReceipt(key,receipt){
    if(key==='hero')writes.push(receipt.patches)
  },
})
await sheetFixture(api,'weapon-inventory','weapon-inventory','WeaponInventoryTest')
assert.equal(writes.length,2)
assert.ok(writes.every(packet=>packet.length===2),'Every transfer must be one atomic edit')
const value=(patches,field)=>patches.find(p=>p.path.join('/')==='values/'+field).value
const bag=patches=>value(patches,'items').sections[0]
const [partial,configured]=writes
assert.deepEqual(bag(partial).slots,{[stack.uid]:0,[legacy.uid]:1})
assert.deepEqual(bag(partial).items,[{...stack,count:3},legacy])
const copies=value(partial,'weapon')
assert.equal(copies.length,2)
assert.equal(new Set(copies.map(row=>row.uid)).size,2)
for(const copy of copies){
  assert.notEqual(copy.uid,stack.uid)
  assert.deepEqual(copy.params,stack.params)
  assert.deepEqual(copy.override,stack.override)
}
assert.deepEqual(bag(configured).slots,{[stack.uid]:0})
assert.deepEqual(bag(configured).items,[{...stack,count:3}])
assert.deepEqual(value(configured,'weapon'),[...copies,{
  uid:legacy.uid,item_id:828,magic_item_id:827,params:legacy.params,override:legacy.override,
}])
console.log('Android verified selected quantity and atomic base choice without changing the remaining cell')
