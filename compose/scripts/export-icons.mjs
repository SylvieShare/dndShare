// The same pinned Lucide icons as Vue. The existing artwork task includes the ISC licence.
import {mkdirSync,writeFileSync} from 'node:fs'
import {join} from 'node:path'

const folder=process.argv[2]
mkdirSync(folder,{recursive:true})
const icons=['award','activity','footprints','star','sword','chart-no-axes-column','notebook-pen','hexagon',
  'folder-plus','user-round-plus','map-pin','landmark','house','compass','trees','door-closed',
  'layers','sticker','lightbulb','group','camera','rotate-3d','scan']
function outline([tag,attrs]) {
  if(tag==='path' && /^[a-zA-Z0-9+ ,.\-]+$/.test(attrs.d))return attrs.d
  if(tag==='circle'){
    const [x,y,r]=[attrs.cx,attrs.cy,attrs.r].map(Number)
    if([x,y,r].every(Number.isFinite)&&r>0)
      return 'M'+(x-r)+' '+y+'a'+r+' '+r+' 0 1 0 '+(2*r)+' 0a'+r+' '+r+' 0 1 0 '+(-2*r)+' 0'
  }
  if(tag==='rect'){
    const [x,y,w,h,r]=[attrs.x,attrs.y,attrs.width,attrs.height,attrs.rx??0].map(Number)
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
