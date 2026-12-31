// The same pinned Lucide icons as Vue. The existing artwork task includes the ISC licence.
import {mkdirSync,writeFileSync,readFileSync,readdirSync} from 'node:fs'
import {join} from 'node:path'

const folder=process.argv[2]
mkdirSync(folder,{recursive:true})
const icons=['hand-heart','bird','scale','circle-dot','crown','skull','flame','maximize-2','palette','calculator','coffee','sunrise','wind','rotate-ccw','arrow-up','arrow-down','audio-lines','hand','heart-plus','shield-plus','circle-off','crosshair','award','activity','footprints','hexagon',
  'folder-plus','user-round-plus','map-pin','landmark','house','compass','trees','door-closed',
  'layers','sticker','lightbulb','group','camera','rotate-3d','scan',
  'door-open','hand-helping','eye-off','hourglass','message-circle','package-open',
  'delete','coins','weight','link','dumbbell','gem','languages','badge-check','flask-round','chevrons-up','scissors','file',
  'target','key-round','gift','git-fork','notebook-pen']
function outline([tag,attrs]) {
  if(tag==='path' && /^[a-zA-Z0-9+ ,.\-]+$/.test(attrs.d))return attrs.d
  if(tag==='line'){
    const [x1,y1,x2,y2]=[attrs.x1,attrs.y1,attrs.x2,attrs.y2].map(Number)
    if([x1,y1,x2,y2].every(Number.isFinite))return 'M'+x1+' '+y1+'L'+x2+' '+y2
  }
  if(tag==='circle'){
    const [x,y,r]=[attrs.cx,attrs.cy,attrs.r].map(Number)
    if([x,y,r].every(Number.isFinite)&&r>0)
      return 'M'+(x-r)+' '+y+'a'+r+' '+r+' 0 1 0 '+(2*r)+' 0a'+r+' '+r+' 0 1 0 '+(-2*r)+' 0'
  }
  if(tag==='rect'){
    const [x,y,w,h,r]=[attrs.x,attrs.y,attrs.width,attrs.height,attrs.rx??0].map(Number)
    if([x,y,w,h,r].every(Number.isFinite)&&w>0&&h>0&&r===0)return 'M'+x+' '+y+'h'+w+'v'+h+'h'+(-w)+'Z'
    if([x,y,w,h,r].every(Number.isFinite)&&w>0&&h>0&&r>0&&r*2<=Math.min(w,h)){
      const corner=(dx,dy)=>'a'+r+' '+r+' 0 0 1 '+dx+' '+dy
      return 'M'+(x+r)+' '+y+'h'+(w-r*2)+corner(r,r)+'v'+(h-r*2)+corner(-r,r)+
        'h'+(2*r-w)+corner(-r,-r)+'v'+(2*r-h)+corner(r,-r)+'Z'
    }
  }
  throw Error('Unsupported Lucide geometry '+tag)
}
for(const name of icons){
  const {__iconData:icon}=await import('../../frontend/node_modules/@lucide/vue/dist/esm/icons/'+name+'.mjs')
  if(icon.size!==24 || !icon.node.length) throw Error('Unexpected shape of '+name)
  const paths=icon.node.map(node=>'  <path android:fillColor="#00000000" android:strokeColor="#FFFFFFFF" '+
    'android:strokeWidth="1.8" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="'+outline(node)+'"/>')
  const xml=['<!-- Source: @lucide/vue. See files/licenses/lucide.txt. -->',
    '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">',
    ...paths,'</vector>',''].join('\n')
  writeFileSync(join(folder,'lucide_'+name.replaceAll('-','_')+'.xml'),xml)
}

// Pinned local assets used by the same tabs in the Vue character editor.
// This narrow importer refuses unsupported geometry instead of dropping a stroke.
const tabs=['tab-stats','tab-skills','tab-personality','tab-magic','tab-weapons','tab-actions',
  'tab-red-net','tab-red-roles','tab-red-cyberware','edit-note','container-box']
function attributes(text) {
  return Object.fromEntries([...text.matchAll(/([A-Za-z-]+)="([^"]*)"/g)].map(([,name,value])=>[name,value]))
}
const conditionDir=new URL('../../frontend/public/static/conditions/',import.meta.url)
const conditions=readdirSync(conditionDir).filter(file=>file.endsWith('.svg')).sort()
  .map(file=>'conditions/'+file.slice(0,-4))
for (const name of [...tabs,...conditions,"rps-rock"]) {
  const condition=name.startsWith('conditions/')
  const rock=name==='rps-rock'
  const source=rock
    ? readFileSync(new URL('../../frontend/src/features/sessions/components/RpsChoiceIcon.vue',import.meta.url),'utf8')
      .match(/<svg\b[^>]*choice === 'rock'[\s\S]*?<\/svg>/)?.[0]??''
    : readFileSync(new URL('../../frontend/public/static/'+name+'.svg',import.meta.url),'utf8')
  const text=condition ? source.replace(/<title[^>]*>[^<]*<\/title>/,'') : source
  const root=attributes(text.match(/<svg\b[^>]*>/)?.[0]??'')
  if(condition){
    const groups=text.match(/<g\b[^>]*>/g)??[]
    const group=attributes(groups[0]??'')
    if(groups.length!==1 || group.fill!=='none' || group['stroke-linecap']!=='round' || group['stroke-linejoin']!=='round')
      throw Error('Unsupported condition icon '+name)
    root['stroke-width']=group['stroke-width']
  }
  const size=root.viewBox==='0 0 24 24'?24:root.viewBox==='0 0 18 18'?18:null
  if (!size || /transform=|<(?![\/!?]|(?:svg|g|circle|path|rect)\b)/.test(text))
    throw Error('Unsupported sheet icon '+name)
  const paths=Array.from(text.matchAll(/<(circle|rect|path)\b([^>]+)\/>/g),([,tag,raw])=>{
    const attrs=attributes(raw)
    const width=Number(attrs['stroke-width']??root['stroke-width'])
    const opacity=Number(attrs.opacity??1)
    const fill=Number(attrs.fill?.match(/,([.0-9]+)\)$/)?.[1]??0)
    if (!(width>0&&width<=5&&opacity>=0&&opacity<=1&&fill>=0&&fill<=1))throw Error('Invalid stroke '+name)
    return '  <path android:fillColor="#FFFFFFFF" android:fillAlpha="'+fill+'" android:strokeColor="#FFFFFFFF" '+
      'android:strokeWidth="'+width+'" android:strokeAlpha="'+opacity+'" android:strokeLineCap="round" '+
      'android:strokeLineJoin="round" android:pathData="'+outline([tag,attrs])+'"/>'
  })
  if (!paths.length) throw Error('Empty sheet icon '+name)
  const xml=[rock?'<!-- Source: RpsChoiceIcon.vue -->':'<!-- Source: frontend/public/static/'+name+'.svg -->',
    '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" '+
      'android:viewportWidth="'+size+'" android:viewportHeight="'+size+'">',
    ...paths,'</vector>',''].join('\n')
  const resource=rock?name:condition?'condition_'+name.split('/')[1]:'sheet_'+name
  writeFileSync(join(folder,resource.replaceAll('-','_')+'.xml'),xml)
}
