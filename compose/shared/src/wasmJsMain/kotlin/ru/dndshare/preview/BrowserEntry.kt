@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
package ru.dndshare.preview

import androidx.compose.ui.window.ComposeViewport
import androidx.compose.runtime.CompositionLocalProvider
import ru.dndshare.preview.maps.LocalTableFullscreen
import kotlin.js.Promise
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.await
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import ru.dndshare.data.*

@JsFun("""async () => {
    try {
        if (document.fullscreenElement) await document.exitFullscreen()
        else await document.documentElement.requestFullscreen()
        return 'ok'
    } catch { return '' }
}""")
private external fun toggleFullscreen():Promise<JsString>
private val browserFullscreen:suspend ()->Boolean={ toggleFullscreen().await<JsString>().toString()=="ok" }

@JsFun("""timeout => {
    const controller=new AbortController()
    const timer=setTimeout(()=>controller.abort(),timeout)
    return {signal:controller.signal,close:()=>{clearTimeout(timer);controller.abort()}}
}""")
private external fun previewController(timeout:Int):JsAny

@JsFun("controller => controller.close()")
private external fun closePreview(controller:JsAny)

internal suspend fun previewRequest(enabled:Boolean,timeout:Int,request:(JsAny?)->Promise<JsString>):String {
    val controller=if (enabled) previewController(timeout) else null
    return try { request(controller).await<JsString>().toString() }
    finally { if (controller!=null) closePreview(controller) }
}

@JsFun("""async (path, method, body, controller) => {
    try {
        const response = await fetch(path, {
            method, body, credentials: 'same-origin', cache: 'no-store', redirect:'error',
            signal: controller?.signal ?? AbortSignal.timeout(30000),
            headers:body===null ? {Accept:'application/json'} : {Accept:'application/json','Content-Type':'application/json'}
        })
        return JSON.stringify({status:response.status,body:await response.text()})
    } catch (failure) { return JSON.stringify({status:0,body:''}) }
}""")
private external fun fetchApi(path: String, method: String, body: String?, controller:JsAny?): Promise<JsString>

@JsFun("""(op,key,expected,value,other,prior,next,guards) => new Promise((resolve,reject) => {
    const open = indexedDB.open('dndshare-compose',1)
    open.onerror = () => reject(open.error)
    open.onupgradeneeded = () => open.result.createObjectStore('records')
    open.onsuccess = () => {
        const db = open.result
        const tx = db.transaction('records',op==='read'?'readonly':'readwrite')
        const store = tx.objectStore('records')
        let output = null
        const profile=op==='read' && other==='profile' ? store.get('profile') : null
        if (op==='clear') store.delete(IDBKeyRange.bound(key,key+'\uffff'))
        else if (op==='keys') {
            const req=store.getAllKeys(IDBKeyRange.bound(key,key+'\uffff'))
            req.onsuccess=()=>{output=JSON.stringify(req.result)}
        } else if (op==='prune') {
            const owner=store.get('profile')
            owner.onsuccess=()=>{
                if ((owner.result??null)===expected) store.delete(IDBKeyRange.bound(key,key+'\uffff'))
            }
        }
        else {
            const write = (k,old,v) => {
                if (old===v) return
                if (v===null) store.delete(k)
                else store.put(v,k)
            }
            const req = store.get(key)
            req.onsuccess = () => {
                const before = req.result ?? null
                if (op==='read') { output=profile ? [before,profile.result??null] : before; return }
                if (before!==expected) return
                if (other===null) {
                    write(key,expected,value)
                    output='ok'
                    return
                }
                const check = store.get(other)
                check.onsuccess = () => {
                    if ((check.result ?? null)!==prior) return
                    const rows=guards===null?[]:Object.entries(JSON.parse(guards))
                    const checkNext=i=>{
                        if(i===rows.length){
                            write(key,expected,value)
                            write(other,prior,next)
                            output='ok'
                            return
                        }
                        const [name,old]=rows[i]
                        const guard=store.get(name)
                        guard.onsuccess=()=>{if((guard.result??null)===old)checkNext(i+1)}
                    }
                    checkNext(0)
                }
            }
        }
        tx.oncomplete=()=>{db.close();resolve(JSON.stringify(output))}
        tx.onabort=()=>{db.close();reject(tx.error)}
    }
}).catch(()=>'error')""")
private external fun transact(op: String, key: String, expected: String?, value: String?,
    other: String?, prior: String?, next: String?, guards:String?): Promise<JsString>

@JsFun("""notify => {
    try {
        const channel=new BroadcastChannel('dndshare-compose-profile')
        channel.onmessage=()=>notify()
        return channel
    } catch {return null}
}""")
private external fun profileChannel(notify:()->Unit):JsAny?

@JsFun("""channel => {try{channel?.postMessage(null)}catch{}}""")
private external fun notifyProfile(channel:JsAny?)

private object BrowserStore : LocalStore,ProfileReader,DraftVault {
    override val draftVault get() = this
    override suspend fun keys(prefix: String) = Json.decodeFromString<List<String>>(requireNotNull(access("keys",prefix)))
    override suspend fun protect(label: String,data: String) = protectDraft(label,data,false).await<JsString>().toString()
    override suspend fun recover(label: String,data: String) = protectDraft(label,data,true).await<JsString>().toString()
    var channel:JsAny?=null
    override suspend fun readWithProfile(key:String):ProfileRead {
        val raw=transact("read",key,null,null,"profile",null,null,null).await<JsString>().toString()
        if (raw=="error") throw Problem(0,"Недоступно хранилище браузера.")
        val pair=Json.decodeFromString<List<String?>>(raw)
        return ProfileRead(pair[0],pair[1])
    }

    private suspend fun access(op: String, key: String, expected: String? = null, value: String? = null,
        second: LocalChange? = null,checks:Map<String,String?> = emptyMap()): String? {
        val guards=if (checks.isEmpty()) null else Json.encodeToString(checks)
        val raw = transact(op, key, expected, value, second?.key, second?.expected, second?.value,guards).await<JsString>().toString()
        if (raw == "error") throw Problem(0, "Недоступно хранилище браузера.")
        val result=Json.decodeFromString<String?>(raw)
        if (result=="ok" && op=="write" && key=="profile" && expected!=value) notifyProfile(channel)
        return result
    }

    override suspend fun read(key: String) = access("read", key)
    override suspend fun replace(key: String, expected: String?, value: String?) =
        access("write", key, expected, value) == "ok"
    override suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String,String?>): Boolean {
        require(first.key != second.key)
        return access("write", first.key, first.expected, first.value, second,checks) == "ok"
    }
    override suspend fun clear(prefix: String, retention: DraftRetention?) {
        if (retention == null) access("clear", prefix)
        else access("prune", prefix, retention.profile)
    }
}

@JsFun("""async (address) => {
    try {
        const response = await fetch(address, {credentials:'same-origin',signal:AbortSignal.timeout(15000)})
        if(!response.ok) throw Error('Image')
        const bytes = new Uint8Array(await response.arrayBuffer())
        if(bytes.length>8388608) throw Error('Image too large')
        let raw = ''
        for(let i=0;i<bytes.length;i+=16384) raw+=String.fromCharCode(...bytes.subarray(i,i+16384))
        return btoa(raw)
    } catch (failure) { return '' }
}""")
private external fun fetchImage(address: String): Promise<JsString>

@JsFun("(bytes,level,w,h) => window.dndDecodeBasis(bytes,level,w,h)")
private external fun basisPixels(bytes: String,level: Int,width: Int,height: Int): Promise<JsString>

@JsFun("""() => {
    const d = new Date()
    return [d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-')
}""")
private external fun localDate(): String

@JsFun("""seconds => new Date(seconds * 1000).toLocaleString('ru-RU', {
    day:'2-digit', month:'2-digit', year:'numeric', hour:'2-digit', minute:'2-digit', second:'2-digit'
})""")
private external fun journalTime(seconds: Double): String

private object BrowserMedia : Media {
    override fun localTimestamp(seconds: Double) = journalTime(seconds)
    override fun today() = localDate()
    override suspend fun basis(bytes: ByteArray,level: Int,width: Int,height: Int): ByteArray? {
        val value = basisPixels(Base64.encode(bytes),level,width,height).await<JsString>().toString()
        return value.takeIf { it.isNotBlank() }?.let { Base64.decode(it) }
    }
    override suspend fun image(address: String) = Base64.decode(fetchImage(address).await<JsString>().toString()).also { check(it.isNotEmpty()) }
    override fun channel() = BrowserChannel()
}

@JsFun("() => location.pathname + location.search + location.hash")
private external fun route(): String

@JsFun("(path, origin) => { if(location.pathname!=='/' || location.search || location.hash!=='#'+path) history.pushState(origin ? {wizard:origin} : null,'','/#'+path) }")
private external fun pushAddress(path: String, origin: String?)

@JsFun("() => typeof history.state?.wizard === 'string' ? history.state.wizard : null")
private external fun savedWizard(): String?

private fun restoredAddress(address: String): String {
    if (appPath(address) != "/chars/preview") return address
    val origin = previewOrigin(address, savedWizard()) ?: return address
    replaceAddress(origin)
    return origin
}

@JsFun("(path) => { if(location.pathname!=='/' || location.search || location.hash!=='#'+path) history.replaceState(history.state,'','/#'+path) }")
private external fun replaceAddress(path:String)

// Crossing a pushState boundary can change both pathname and fragment.
// Browsers then dispatch popstate without necessarily dispatching hashchange.
@JsFun("""(f) => {
    let traversed;
    const restore = () => f(location.pathname + location.search + location.hash);
    window.addEventListener('popstate', () => {
        traversed = location.href;
        restore();
    });
    window.addEventListener('hashchange', event => {
        if (event.newURL === location.href && event.newURL !== traversed) restore();
        traversed = undefined;
    });
}""")
private external fun onChange(f: (String) -> Unit)

@JsFun("""(path, message, fail) => {
    const source = new EventSource(path)
    source.addEventListener('update', event => message(event.data))
    source.addEventListener('message', event => message(event.data))
    source.onerror = () => { source.close(); fail() }
    return () => source.close()
}""")
private external fun subscribe(path: String, message: (String) -> Unit, fail: () -> Unit): () -> Unit

private val browserEvents = EventStream { path ->
    callbackFlow {
        val disconnect = subscribe(path, { if (!trySend(it).isSuccess) close() }, { close() })
        awaitClose { disconnect() }
    }
}

@JsFun("""(title,markup) => {
    const frame=document.createElement('iframe')
    frame.title=title
    frame.setAttribute('sandbox','allow-same-origin allow-modals')
    frame.style.cssText='position:fixed;left:-10000px;top:0;width:800px;height:1100px;border:0'
    const remove=()=>frame.remove()
    frame.onload=()=>{
        const view=frame.contentWindow
        view.addEventListener('afterprint',remove,{once:true})
        view.focus()
        view.print()
    }
    frame.srcdoc=markup
    document.body.appendChild(frame)
    setTimeout(remove,120000)
}""")
private external fun printPage(title: String, markup: String)

@JsFun("""(select, cancel) => {
    window.addEventListener('keydown', event => {
        if (event.code === 'KeyE' && event.altKey && event.shiftKey && !event.repeat) {
            event.preventDefault()
            event.stopImmediatePropagation()
            select()
        } else if (event.code === 'Escape' && cancel()) {
            event.preventDefault()
            event.stopImmediatePropagation()
        }
    }, true)
}""")
private external fun reportShortcut(select: () -> Unit, cancel: () -> Boolean)

@JsFun("""report => {
    const error=e=>report(e.target===window?1:3,e.lineno|0,e.colno|0)
    const rejection=()=>report(2,0,0)
    window.addEventListener('error',error,true)
    window.addEventListener('unhandledrejection',rejection)
    return {remove:()=>{
        window.removeEventListener('error',error,true)
        window.removeEventListener('unhandledrejection',rejection)
    }}
}""")
private external fun browserIssues(report:(Int,Int,Int)->Unit):JsAny

@JsFun("handle=>handle.remove()")
private external fun stopBrowserIssues(handle:JsAny)

private val issueListener=IssueSource { report->
    val handle=browserIssues(report)
    val remove:()->Unit={stopBrowserIssues(handle)}
    remove
}

@JsFun("""(notify) => {
    const changed = () => notify(document.visibilityState === 'visible')
    document.addEventListener('visibilitychange', changed)
    changed()
}""")
private external fun observeForeground(notify: (Boolean) -> Unit)

@JsFun("""notify => window.addEventListener('online', () => notify())""")
private external fun observeReconnect(notify: () -> Unit)

@JsFun("""path => window.dndLegacyPage?.(path) || ''""")
private external fun legacyPage(path: String): String

@JsFun("""notify => {
    const media=window.matchMedia('(prefers-reduced-motion: reduce)')
    const update=()=>notify(media.matches)
    media.addEventListener('change',update)
    update()
}""")
private external fun observeMotion(notify:(Boolean)->Unit)

// Compose's focus requester only moves focus within the scene. A fresh deep link
// can leave DOM focus on body, with no keyboard events reaching the canvas.
@JsFun("""() => {
    if (document.activeElement!==document.body || !document.hasFocus()) return
    const root=document.getElementById('dnd-root')
    if (!root) return
    const scenes=[root,...root.querySelectorAll('div')]
    for (const scene of scenes) {
        const canvas=scene.shadowRoot?.querySelector('canvas') ?? scene.querySelector('canvas')
        if (canvas && canvas.getClientRects().length) {
            canvas.focus({preventScroll:true})
            return
        }
    }
}""")
private external fun requestWorkspaceFocus()

fun main() {
    val profileSignal=androidx.compose.runtime.mutableIntStateOf(0)
    BrowserStore.channel=profileChannel { profileSignal.intValue++ }
    val reducedMotion=androidx.compose.runtime.mutableStateOf(false)
    observeMotion { reducedMotion.value=it }
    val foreground = androidx.compose.runtime.mutableStateOf(true)
    val foregroundStart=androidx.compose.runtime.mutableIntStateOf(0)
    val networkRestored=androidx.compose.runtime.mutableIntStateOf(0)
    observeReconnect { networkRestored.intValue++ }
    observeForeground { visible ->
        if (visible && !foreground.value) foregroundStart.intValue++
        foreground.value=visible
    }
    val transport = Transport { path, method, body ->
        require(path.startsWith("/api/"))
        Json.decodeFromString<Response>(previewRequest(path.endsWith("/preview-context"),30000) {
            fetchApi(path,method,body,it)
        })
    }
    val client = Client(transport, BrowserStore, browserEvents, BrowserPhotos, BrowserPriorStorage)
    // Start the existing profile check while the viewport is being prepared.
    // The first composition awaits this same operation, including its offline/error handling.
    val initialSession=MainScope().async(start=CoroutineStart.UNDISPATCHED) { client.account.restore() }
    val navigation = Navigation(restoredAddress(route())) { path ->
        pushAddress(path, previewOrigin(path, route()))
    }
    navigation.replaceAddress=::replaceAddress
    navigation.legacyPage=::legacyPage
    onChange { navigation.restore(restoredAddress(it)) }
    reportShortcut({
        if (!navigation.auth && !navigation.settings && !navigation.picker) navigation.report = true
    }, {
        val active = navigation.report
        if (active) navigation.report = false
        active
    })
    ComposeViewport(viewportContainerId = "dnd-root") {
        CompositionLocalProvider(LocalTableFullscreen provides browserFullscreen,LocalReducedMotion provides reducedMotion.value,
            LocalProfileSignal provides profileSignal.intValue,LocalWorkspaceFocus provides { requestWorkspaceFocus() }) {
            DndApp(client, BrowserMedia, navigation, browserSheetEngine, photos = BrowserPhotos, uploads = BrowserUploads, platform = "web", initialSession=initialSession, foreground=foreground.value, foregroundStart=foregroundStart.intValue, networkRestored=networkRestored.intValue, issueSource=issueListener, printer = SheetPrinter(::printPage))
        }
    }
}
