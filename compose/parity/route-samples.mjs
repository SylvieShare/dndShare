import {areas} from './registry.mjs'

// The catch-all describes a router fallback, not an offline entitlement for
// arbitrary paths. Every other registered URL gets a concrete navigation.
const values={uuid:'hero',code:'demo',articleSlug:'basics',systemSlug:'cyberpunk',versionSlug:'red'}
export const routeSamples=Object.values(areas).flatMap(area=>area[5].split(' ').filter(Boolean))
  .filter(path=>path!=='/:pathMatch(.*)*')
  .map(path=>path.replace(/:(\w+)/g,(_,key)=>{
    if(!Object.hasOwn(values,key))throw Error('Missing sample for '+key)
    return values[key]
  }))
export const composeSamples=[
  '/music','/search?q=magic','/chars/new/cyberpunk-red','/maps/editor/map1',
  '/handbook/item/190?sourceVersionId=1','/handbook/dictionary/1/24',
  '/char/hero?tab=weapons','/sessions/table?view=events','/index.html',
]
