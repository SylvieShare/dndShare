import fs from 'node:fs'
import path from 'node:path'
import assert from 'node:assert/strict'
import {root,openRuleServer} from './vue-rules.mjs'

const server=await openRuleServer()
try{
  const area='/src/features/character-editor/'
  const settings=await server.ssrLoadModule(area+'lib/magicItemSettings.js')
  const armor=await server.ssrLoadModule(area+'lib/magicArmor.js')
  const physical=await server.ssrLoadModule(area+'lib/magicWeapons.js')
  const transfer=await server.ssrLoadModule(area+'lib/weaponBonusTransfer.js')
  const slots=await server.ssrLoadModule(area+'blocks/dnd/lib/inventorySpaces.js')
  const charges=await server.ssrLoadModule('/src/shared/lib/itemInitialCharges.js')
  const base=await server.ssrLoadModule('/src/features/items/lib/magicEquipmentBases.js')
  const input=JSON.parse(fs.readFileSync(path.join(root,'compose/rules/build/test-equipment/client.json'),'utf8'))
  const catalogue=new Map(input.catalogue.map(row=>[String(row.id),row]))
  const cloak=catalogue.get('22')
  const relic=catalogue.get('29')
  for(const item of input.catalogue) {
    assert.equal(base.eligibleMagicBase(cloak,item,'armor_base'),item.id===21)
    assert.equal(base.eligibleMagicBase(relic,item,'weapon'),item.id===28)
  }
  assert.equal(slots.canEquipInventoryItem(cloak),true)
  assert.equal(slots.canEquipInventoryItem(relic),false)
  const params=charges.initializeItemCharges({armor_base_item_id:21},4)
  assert.deepEqual(input.configured,{item_id:22,params})
  const equipped=structuredClone(input.packed)
  assert.ok(slots.toggleInventoryEquipment(equipped.items,input.id))
  assert.deepEqual(equipped,input.equipped)
  const active={...equipped,...settings.setInstanceAttunement(equipped,cloak,input.id,true)}
  assert.deepEqual(active.items,input.active.items)
  const actual=armor.resolveMagicArmor(cloak,active.items.equipped[0],catalogue,active)
  for(const name of ['armor','subtype','strength_required','stealth_disadvantage'])
    assert.deepEqual(actual.data[name],input.armor[name],name)
  assert.deepEqual(physical.createWeaponInstance(relic,{item_id:29,params:{}}),input.setup)
  const changed={...input.ready,...transfer.setWeaponBonusTransfer(input.ready,catalogue,input.selected,2,true)}
  assert.deepEqual(changed.weapon,input.transfer.weapon)
  assert.deepEqual(transfer.transferArmorEffects(changed,catalogue).map(rule=>rule.value),[2])
  console.log('Vue and Kotlin agree on item bases, charges, slots, attunement, armor and bonus transfer')
} finally { await server.close() }
