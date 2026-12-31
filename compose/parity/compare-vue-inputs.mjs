// Migration-only differential check. Never imported by the application build.
import assert from 'node:assert/strict'
import {execFileSync} from 'node:child_process'
import {mkdtempSync,readFileSync,readdirSync,statSync,rmSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join,resolve} from 'node:path'
import {fileURLToPath} from 'node:url'

const root=fileURLToPath(new URL('../../',import.meta.url))
const compose=join(root,'compose')
const src=join(root,'frontend/src')
const content=join(compose,'shared/content')
const contract=JSON.parse(readFileSync(join(compose,'parity/vue-contract.json'),'utf8'))
const text=file=>readFileSync(file,'utf8').replaceAll('\r\n','\n')
const same=(a,b)=>assert.ok(readFileSync(a).equals(readFileSync(b)), 'Content differs: '+b)
const files=dir=>readdirSync(dir).sort()
const script=(name,...args)=>execFileSync(process.execPath,[join(compose,'scripts',name+'.mjs'),...args],{stdio:'inherit'})
const dir=mkdtempSync(join(tmpdir(),'dndshare-compare-'))
try {
  assert.deepEqual(readdirSync(join(src,'features'),{withFileTypes:true}).filter(e=>e.isDirectory()).map(e=>e.name).sort(),[...contract.vue].sort())
  assert.deepEqual([...text(join(src,'app/router.js')).matchAll(/^\s*path:\s*['"]([^'"]+)['"]/gm)].map(m=>m[1]),contract.routes)
  for(const name of contract.roots) assert.ok(statSync(resolve(src,name)).isDirectory(),name)
  for(const name of contract.references) assert.ok(statSync(resolve(root,name)).isFile(),name)
  const local=JSON.parse(text(join(compose,'parity/legacy-local.json')))
  const sites=readdirSync(src,{recursive:true}).map(name=>name.replaceAll('\\','/'))
    .filter(name=>/\.(?:[cm]?[jt]sx?|vue)$/.test(name) && !/\.(test|spec)\./.test(name))
    .filter(name=>/\b(?:localStorage|sessionStorage|indexedDB|usePersistedDraft)\b/.test(text(join(src,name))))
  assert.deepEqual(sites.sort(),Object.values(local).flat().sort(),'Review changed browser storage users before cutover')
  console.log('Checked',sites.length,'direct browser storage references by source file')
  const revision=text(join(src,'features/tutorials/lib/tutorialIdentity.js')).match(/TUTORIAL_REVISION\s*=\s*(\d+)/)?.[1]
  assert.equal(Number(revision),contract.tutorialRevision,'Review changed Vue tutorial flow')
  const clientRevision=Number(text(join(content,'tutorial-revision.txt')).trim())
  assert.ok(Number.isInteger(clientRevision) && clientRevision>=contract.tutorialRevision && clientRevision<=10000,
    'Compose tutorial revision must remain compatible with existing progress')
  const handbook=join(src,'features/handbook/rules')
  script('export-rules',handbook,join(dir,'vue'))
  const {ruleSearchCases}=await import('./rule-search-cases.mjs')
  assert.deepEqual(await ruleSearchCases(handbook),JSON.parse(text(join(compose,'parity/rule-search.json'))),
    'Review Vue search rankings and section anchors')
  console.log('Verified player rule search against Vue')
  const readers=join(compose,'shared/src/commonMain/kotlin/ru/dndshare/preview/catalogue')
  for(const [file,target] of [['components/RulesLicense.vue','RuleReader.kt'],
    ['pages/ViewCyberpunkRedRules.vue','Reading.kt'],['pages/ViewDnd5e2024Rules.vue','Reading.kt']]){
    const template=text(join(handbook,file)).split('</template>')[0]
    const links=[...template.matchAll(/href="(https:\/\/[^"]+)"/g)].map(match=>match[1])
    assert.ok(links.length,'Expected publisher references in '+file)
    const reader=text(join(readers,target))
    for(const link of links)assert.ok(reader.includes(link),'Missing rules reference '+link)
    if(file.endsWith('RulesLicense.vue')){
      const attribution=template.split('class="rules-attribution">')[1].split('</p>')[0]
        .replace(/<[^>]*>/g,'').replace(/\s+/g,' ').trim()
      assert.ok(attribution.length>100 && reader.includes(attribution),'Review SRD attribution')
    }
  }
  script('pack-content',join(content,'rules'),join(dir,'compose'))
  script('export-icons',join(dir,'icons'))
  for(const [a,b] of [[join(dir,'vue'),join(dir,'compose')],[join(dir,'icons'),join(content,'vectors')]]) {
    assert.deepEqual(files(a),files(b))
    for(const file of files(a))same(join(a,file),join(b,file))
    console.log(files(a).length,'matching files in',b)
  }
  const images=join(content,'illustrations')
  for(const name of files(images)){
    if(name.startsWith('map_category_')){
      const tile=name.slice('map_category_'.length).replaceAll('_','-')
      same(join(src,'assets/maps/tile-types',tile),join(images,name))
      continue
    }
    const source=name.startsWith('game_loop_')?join(handbook,'assets'):
      name.startsWith('spell_stat_')?join(src,'assets/ui'):join(root,'frontend/public')
    same(join(source,name.replaceAll('_','-')),join(images,name))
  }
  const decals=join(compose,'decals/sources')
  for(const name of files(decals)) assert.equal(text(join(decals,name)),text(join(root,'frontend/public/images/maps/decals',name)))
  script('export-decals','--check')
  script('export-names','--check')
  const three=join(root,'frontend/node_modules/three')
  const decoder=join(compose,'texture/web')
  for(const name of ['basis_transcoder.js','basis_transcoder.wasm'])same(join(three,'examples/jsm/libs/basis',name),join(decoder,name))
  same(join(three,'LICENSE'),join(decoder,'three.txt'))
  // Both frozen copies can agree with each other while drifting from Vue.
  execFileSync(process.execPath,[join(root,'frontend/scripts/character-rules-fixtures.mjs'),'--check'],
    {cwd:join(root,'frontend'),stdio:'inherit'})
  assert.equal(text(join(compose,'fixtures/reference/character-rules.json')),
    text(join(root,'native/fixtures/character-rules.json')),'Update the Compose rule fixture from verified Vue output')
  const fixtures=join(root,'frontend/tests/maps/fixtures/data')
  const maps=join(compose,'fixtures/maps')
  assert.deepEqual(files(fixtures),files(maps))
  for(const name of files(maps)){
    if(/\.(glb|ktx2)$/.test(name))same(join(fixtures,name),join(maps,name))
    else assert.equal(text(join(fixtures,name)),text(join(maps,name)))
  }
  const patch=text(join(src,'shared/lib/documentPatch.js'))
  const fixture=text(join(compose,'scripts/fixture-patch.mjs'))
  for (const [start,end] of [['const blocked','export function sameDocument'],['const identity','export function collectionIdentity'],
    ['export function documentTarget','// Rebase only']]){
    const a=patch.indexOf(start), b=patch.indexOf(end,a)
    assert.ok(a>=0 && b>a,'Missing reference patch operation '+start)
    assert.ok(fixture.includes(patch.slice(a,b).trim().replace('export const copyDocument','const copyDocument')
      .replace('export function documentTarget','function documentTarget')),start)
  }
  console.log('Verified routes, feature roots, references, guide revision, illustrations, decoder, licence and fixtures.')
} finally {
  rmSync(dir,{recursive:true,force:true})
}
