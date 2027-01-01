const root=document.getElementById('dnd-root')
const base=document.createElement('base')
base.href=new URL('./',import.meta.url).href
document.head.prepend(base)

// Menu navigation and the no-Wasm fallback must agree about the old client.
// Hash routes use the path history expected by Vue. Never let a route pick the origin.
window.dndLegacyPage = route => {
  const origin=root.dataset.alternate
  if(!['https://dndshare.ru','https://legacy.dndshare.ru'].includes(origin)||origin===location.origin)return ''
  if(!route.startsWith('/')||route.startsWith('//')||route.includes('\\'))return origin+'/'
  const url=new URL(origin+route)
  if(url.origin!==origin)return ''
  const parts=url.pathname.split('/').slice(1)
  if(parts[0]==='handbook' && ['item','objects','dictionary'].includes(parts[1]) && /^\d+$/.test(parts[2])){
    const kind=parts[1]
    url.pathname='/handbook/'+(kind==='item'?'objects':kind)
    url.searchParams.set(kind==='item'?'item':'type',parts[2])
    if(kind==='dictionary' && /^\d+$/.test(parts[3]))url.searchParams.set('item',parts[3])
  }else if(parts[0]==='maps' && parts[1]==='editor' && parts[2]){
    url.pathname='/maps/editor'
    url.searchParams.set('id',parts[2])
  }else if(parts[0]==='chars' && parts[1]==='new' && parts[2]){
    url.pathname='/chars/new'
    url.searchParams.set('system',parts[2])
  }else if(parts[0]==='search')url.pathname='/handbook/objects'
  else if(parts[0]==='music')url.pathname='/sessions'
  else if(url.pathname==='/chars/preview')url.pathname='/chars'
  return url.href
}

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
  const href=window.dndLegacyPage(location.hash.startsWith('#/')?location.hash.slice(1):location.pathname+location.search+location.hash)
  if(href){
    const alternate=document.createElement('a')
    alternate.style.color='#cbb3ff'
    alternate.href=href
    const target=new URL(href)
    const item=target.searchParams.get('item')
    if(target.pathname==='/handbook/objects' && /^\d+$/.test(item) && !target.searchParams.has('type')){
      // A direct Compose item link has no collection. Older Vue requires one.
      fetch('/api/items/by-ids?ids='+item,{credentials:'same-origin',cache:'no-store'})
        .then(response=>response.ok?response.json():null)
        .then(data=>{
          const row=data?.items?.find(entry=>String(entry.id)===item)
          if(Number.isSafeInteger(row?.typeId) && row.typeId>0){
            target.searchParams.set('type',String(row.typeId))
            alternate.href=target.href
          }
        }).catch(()=>{}) // A failed lookup still leaves a link to the handbook.
    }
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

// Firefox can finish an IME commit before Compose drains its first
// beforeinput. In that case only compositionend should commit the text.
// Longer compositions still need the initial preedit in the backing field.
function coordinateFirefoxComposition(root) {
  const starts=new WeakMap()
  const fieldOf=event=>event.composedPath()[0]
  root.addEventListener('compositionstart',event=>{
    const field=fieldOf(event)
    if(!field.classList?.contains('compose-backing-field') || field.selectionStart!==field.selectionEnd)return
    const state={}
    starts.set(field,state)
    requestAnimationFrame(()=>{
      if(starts.get(field)!==state)return
      starts.delete(field)
      if(!state.preedit || !field.isConnected || field.getRootNode().activeElement!==field)return
      field.dispatchEvent(new InputEvent('beforeinput',state.preedit))
    })
  },true)
  root.addEventListener('beforeinput',event=>{
    const field=fieldOf(event)
    const state=starts.get(field)
    if(!state)return
    // A second preedit already replaces the first. Let Compose handle it.
    if(state.preedit || event.inputType!=='insertCompositionText' || !event.isComposing || event.data==null){
      starts.delete(field)
      return
    }
    state.preedit=event
    event.stopPropagation()
  },true)
  const clear=event=>starts.delete(fieldOf(event))
  root.addEventListener('compositionend',clear,true)
  root.addEventListener('focusout',clear,true)
}

function preserveEditBeforeTab(root) {
  // The backing input and Compose's edit buffer can be one frame apart.
  // Allow one full render before moving focus. Never copy or reinsert field text.
  const pending=new WeakMap()
  root.addEventListener('focusout',event=>pending.delete(event.composedPath()[0]),true)
  root.addEventListener('input',event=>{
    const field=event.composedPath()[0]
    if(!field.classList?.contains('compose-backing-field') || event.isComposing)return
    const edit={}
    pending.set(field,edit)
    requestAnimationFrame(()=>requestAnimationFrame(()=>{
      if(pending.get(field)!==edit)return
      pending.delete(field)
      if(!edit.tab || !field.isConnected || field.getRootNode().activeElement!==field)return
      field.dispatchEvent(new KeyboardEvent('keydown',edit.tab))
      if(edit.up)field.dispatchEvent(new KeyboardEvent('keyup',edit.up))
    }))
  },true)
  function tab(event) {
    if(event.key!=='Tab'||event.isComposing||event.altKey||event.ctrlKey||event.metaKey)return
    const field=event.composedPath()[0], edit=pending.get(field)
    if(!edit)return
    if(event.type==='keydown')edit.tab=event
    else if(edit.tab)edit.up=event
    else return
    event.preventDefault()
    event.stopImmediatePropagation()
  }
  root.addEventListener('keydown',tab,true)
  root.addEventListener('keyup',tab,true)
}

async function start() {
  if(typeof WebAssembly==='undefined'||!WebAssembly.validate(new Uint8Array([0,97,115,109,1,0,0,0,1,3,1,95,0]))){
    fail('Браузер не поддерживает WebAssembly GC. Обновите браузер и повторите попытку.')
    return
  }
  // WebKit transfers fetch preloads twice, even with matching credentials.
  // This is only a network hint. Webpack loads both modules on every engine.
  // Blink also advertises AppleWebKit. iOS CriOS/FxiOS still use WebKit.
  const ua=navigator.userAgent
  const webkit=ua.includes('AppleWebKit/') && !/(?:Chrome|Chromium)\//.test(ua)
  if(!webkit){
    for(const file of [/* application wasm */]){
      const hint=document.createElement('link')
      hint.rel='preload'
      hint.as='fetch'
      hint.crossOrigin='anonymous'
      hint.type='application/wasm'
      hint.href=new URL(file,base.href).href
      document.head.append(hint)
    }
  }
  // Existing shared links keep their path and query until navigation changes the screen.
  await Promise.all([load('basis.js'),load('sheet-loader.js')])
  if(typeof window.dndDecodeBasis!=='function'||typeof window.dndSheet!=='function')throw Error('Missing runtime')
  if(/Firefox\//.test(ua))coordinateFirefoxComposition(root)
  preserveEditBeforeTab(root)
  await load('dndshare.js')
  // Compose may render into a shadow tree. Wait for the first canvas before
  // precaching so Cache.addAll never races streaming Wasm compilation.
  function mounted(node) {
    return !!node.querySelector('canvas') || Array.from(node.querySelectorAll('*')).some(el=>el.shadowRoot && mounted(el.shadowRoot)) ||
      !!(node.shadowRoot && mounted(node.shadowRoot))
  }
  for(let i=0;!mounted(root);i++){
    if(i===352)throw Error('Viewport unavailable')
    await new Promise(resolve=>setTimeout(resolve,i<120?16:250))
  }
  document.getElementById('dnd-loading')?.remove()
  if('serviceWorker' in navigator){
    navigator.serviceWorker.register('/dnd-worker.js',{updateViaCache:'none'}).catch(error=>console.warn('Офлайн-запуск недоступен.',error))
  }
}
start().catch(()=>fail('Не удалось загрузить приложение. Проверьте подключение к интернету.'))
