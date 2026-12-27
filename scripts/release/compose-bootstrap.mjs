const root=document.getElementById('dnd-root')
const base=document.createElement('base')
base.href=new URL('./',import.meta.url).href
document.head.prepend(base)

// Only the URL is carried across origins. Both cookies and offline data stay host-local.
function fail(message) {
  const box=document.createElement('div')
  box.style.cssText='max-width:32rem;margin:20vh auto;padding:24px;color:#ece9f0;font:17px/1.5 system-ui'
  const title=document.createElement('h2')
  title.textContent='DnD Share'
  const reason=document.createElement('p')
  reason.textContent=message
  const retry=document.createElement('button')
  retry.style.cssText='display:block;margin:20px 0;padding:10px 18px;font:inherit;background:#7956cd;color:white;border:0;border-radius:10px'
  retry.textContent='Повторить'
  retry.onclick=()=>location.reload()
  box.append(title,reason,retry)
  const origin=root.dataset.alternate
  if(origin && origin!==location.origin){
    const alternate=document.createElement('a')
    alternate.style.color='#cbb3ff'
    alternate.href=origin+location.pathname+location.search+location.hash
    alternate.textContent='Открыть прежнюю версию'
    box.append(alternate)
  }
  document.getElementById('dnd-loading')?.remove()
  root.replaceChildren(box)
}

function load(file) {
  return new Promise((resolve,reject)=>{
    const script=document.createElement('script')
    script.src=new URL(file,base.href).href
    script.onload=resolve
    script.onerror=reject
    document.head.append(script)
  })
}

async function start() {
  if(typeof WebAssembly==='undefined'||!WebAssembly.validate(new Uint8Array([0,97,115,109,1,0,0,0,1,3,1,95,0]))){
    fail('Браузер не поддерживает WebAssembly GC. Обновите браузер и повторите попытку.')
    return
  }
  // Existing shared links keep their path and query until navigation changes the screen.
  await Promise.all([load('basis.js'),load('sheet-loader.js')])
  if(typeof window.dndDecodeBasis!=='function'||typeof window.dndSheet!=='function')throw Error('Missing runtime')
  await load('dndshare.js')
  // Compose may render into a shadow tree. Wait for the first canvas before
  // precaching so Cache.addAll never races streaming Wasm compilation.
  function mounted(node) {
    return !!node.querySelector('canvas') || Array.from(node.querySelectorAll('*')).some(el=>el.shadowRoot && mounted(el.shadowRoot)) ||
      !!(node.shadowRoot && mounted(node.shadowRoot))
  }
  for(let i=0;!mounted(root);i++){
    if(i===240)throw Error('Viewport unavailable')
    await new Promise(resolve=>setTimeout(resolve,250))
  }
  document.getElementById('dnd-loading')?.remove()
  if('serviceWorker' in navigator){
    navigator.serviceWorker.register('/dnd-worker.js',{updateViaCache:'none'}).catch(error=>console.warn('Офлайн-запуск недоступен.',error))
  }
}
start().catch(()=>fail('Не удалось загрузить приложение. Проверьте подключение к интернету.'))
