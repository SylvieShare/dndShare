import fs from 'node:fs'
import path from 'node:path'
import assert from 'node:assert/strict'
import {root,openRuleServer} from './vue-rules.mjs'

// Replay the shared JVM fixture through the current Vue editor. IDs differ,
// so compare their relationships and the model data, never raw UUID strings.
function canonical(doc) {
  const result=structuredClone(doc)
  const ids=new Map()
  for (const key of ['tiles','objects','areas','decals','lights']) {
    for(const [index,row] of (doc[key]||[]).entries()) {
      assert.ok(row.id && !ids.has(row.id))
      ids.set(row.id,key+'-'+index)
    }
  }
  return JSON.parse(JSON.stringify(result,(_,value)=>ids.get(value)??(
    typeof value==='number'?Math.round(value*10000)/10000:value)))
}
const server=await openRuleServer()
try {
  const base='/src/features/maps/'
  const {editorClipboard}=await server.ssrLoadModule(base+'composables/editorClipboard.js')
  const {groupRotationPivot}=await server.ssrLoadModule(base+'lib/mapGroupRotation.js')
  const {assignArea,pruneAreas,DEFAULT_AREA_COLOR}=await server.ssrLoadModule(base+'lib/mapAreas.js')
  const {pruneDecals}=await server.ssrLoadModule(base+'lib/mapDecals.js')
  const {dependentTiles}=await server.ssrLoadModule(base+'lib/tileStructure.js')
  const file=path.join(root,'compose/data/build/test-maps/structure.json')
  const {document,models,copied,removed,surfaceHeight,turned,mirrored}=JSON.parse(fs.readFileSync(file,'utf8'))
  const doc=structuredClone(document)
  const ref=value=>({value})
  const catalogue=Object.values(models)
  const e={
    draft:ref({document:doc}),selectedTiles:ref(doc.tiles.map(t=>t.id)),selectedObjects:ref([]),
    selection:ref(null),tool:ref('select'),selectedModel:ref(''),placementHint:ref(null),
    previewTile:ref(null),previewObject:ref(null),error:ref(''),catalogue:ref(catalogue),
    tileDrag:{cancel(){}},change(fn){fn(e.draft.value)},
    setTileSelection(ids){this.selectedTiles.value=ids},
    setObjectSelection(ids){this.selectedObjects.value=ids}
  }
  const {editorGroupRotation}=await server.ssrLoadModule(base+'composables/editorGroupRotation.js')
  const {editorGroupMirror}=await server.ssrLoadModule(base+'composables/editorGroupMirror.js')
  const selection={...e,draft:ref({document:structuredClone(document)}),selectedTiles:ref([doc.tiles[0].id]),
    change(fn){fn(this.draft.value)}}
  const rotate=editorGroupRotation(selection)
  const mirror=editorGroupMirror(selection)
  assert.ok(rotate())
  assert.equal(selection.error.value,'')
  assert.deepEqual(canonical(selection.draft.value.document),canonical(turned))
  assert.ok(mirror())
  for(const tile of selection.draft.value.document.tiles) if(tile.mirrored===false)delete tile.mirrored
  assert.deepEqual(canonical(selection.draft.value.document),canonical(mirrored))
  const clipboard=editorClipboard(e)
  assert.ok(clipboard.copy())
  const pivot=groupRotationPivot(doc.tiles,doc.objects.filter(o=>o.placement),catalogue)
  assert.ok(clipboard.begin(pivot))
  assert.equal(e.previewTile.value.valid,false)
  clipboard.paste(pivot)
  assert.deepEqual(doc,document)
  const point={x:pivot.x+2,y:pivot.y+1}
  clipboard.paste(point)
  assert.equal(doc.tiles.length,4)
  assert.equal(doc.objects.length,3)
  assert.equal(doc.decals.length,2)
  doc.areas.push({id:'group',name:'Второй этаж',hidden:false,fog:false,color:DEFAULT_AREA_COLOR,tileIds:[],objectIds:[]})
  assignArea(doc,'group',{tiles:e.selectedTiles.value,objects:e.selectedObjects.value})
  // Vue keeps the resolved elevation on its temporary drawing object.
  // Go's battlemap.Object stores the placement only. Verify the computed
  // height against Kotlin before comparing the actual document fields.
  const table=doc.objects.at(-1)
  assert.ok(Math.abs(table.elevation-surfaceHeight)<.00001)
  delete table.elevation
  assert.deepEqual(canonical(doc),canonical(copied))
  const ids=new Set(dependentTiles(doc,catalogue,[doc.tiles[2].id]))
  doc.tiles=doc.tiles.filter(t=>!ids.has(t.id))
  doc.objects=doc.objects.filter(o=>!ids.has(o.placement?.tileId))
  pruneAreas(doc)
  pruneDecals(doc)
  assert.deepEqual(canonical(doc),canonical(removed))
  console.log('Vue and Kotlin agree on rotation, reflection, occupied cells, group copy, area membership and dependent removal')
} finally { await server.close() }
