package ru.dndshare.preview

import androidx.compose.runtime.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*

internal data class SheetPreview(val saved: SavedSheet, val library: Library)

/** A preview is an in-memory sheet. After process loss reopen the persisted
 * wizard only when the immediately preceding entry is a valid creation route. */
internal fun previewOrigin(destination: String, previous: String?): String? {
    if (appPath(destination) != "/chars/preview" || previous == null) return null
    val route = appPath(previous) ?: return null
    return route.takeIf {
        it == "/chars/new" || it.startsWith("/chars/new/") ||
            (it.startsWith("/join/") && it.endsWith("?create=1"))
    }
}

/** Only application routes enter history. Network paths and arbitrary URLs never do. */
class Navigation(initial: String = "/", private val publish: (String) -> Unit = {}) {
    private var start = "/"
    private val stack = mutableStateListOf(start)
    val current get() = stack.last()
    val canGoBack get() = stack.size > 1
    fun history(): List<String> = stack.toList()

    fun restoreHistory(routes: List<String>) {
        stack.clear()
        stack.add(start)
        preview = null
        val entries = routes.takeLast(63)
        entries.forEachIndexed { index, route ->
            if (previewOrigin(route, entries.getOrNull(index - 1)) == null) appPath(route)?.let(::restore)
        }
    }
    internal var legacyPage: ((String) -> String)? = null
    private var owner: Long? = null
    internal var guestWizard by mutableStateOf<GuestWizard?>(null)
    internal fun loginForWizard(receipt: GuestWizard) {
        guestWizard = receipt
        login()
    }

    private var interrupted by mutableStateOf<Pair<Long,String>?>(null)
    internal val renewingSession get() = interrupted != null

    internal fun cancelAuth() {
        interrupted = null
        auth = false
        guestWizard = null
    }
    internal var preview by mutableStateOf<SheetPreview?>(null)
    var auth by mutableStateOf(false)
    var register by mutableStateOf(false)
    var creatingSession by mutableStateOf(false)
    var picker by mutableStateOf(false)
    var report by mutableStateOf(false)
    internal var collectionTitle by mutableStateOf<ItemType?>(null)
    internal var catalogueQuery by mutableStateOf<Pair<Long,String>?>(null)
    var search by mutableStateOf(false)
    var settings by mutableStateOf(false)

    private var onLeave:((()->Unit)->Boolean)?=null
    private var sequence=0L

    /** One active screen can defer navigation until it has resolved its own
     * unsaved work. A new destination or a disposed screen invalidates a
     * previous confirmation, including a callback from a different account. */
    internal fun protectExit(intercept:(()->Unit)->Boolean):()->Unit {
        onLeave=intercept
        return { if (onLeave===intercept) onLeave=null }
    }

    init { restore(initial) }

    fun restore(route:String)=move(route,external=true)

    /** First resolution keeps incoming links. A known owner leaving also
     * invalidates deferred navigation and overlays from that workspace. */
    internal fun resolveOwner(id: Long?, expired: Boolean = false) {
        val previous = owner
        val leaving = previous != null && previous != id
        owner = id
        if (!leaving) {
            setStartPage(id != null)
            if (id != null && interrupted != null) {
                val resume = interrupted?.takeIf { it.first == id }?.second
                cancelAuth()
                if (resume != null) go(resume)
            }
            return
        }
        // The visible map is authorized by its public code. Its surrounding navigation still belongs to the owner.
        val publicMap = current.takeIf { it.startsWith("/map-screen/") }
        // Never put a private return address in a guest URL or a saved navigation stack.
        val resume = current.takeIf { route ->
            expired && id == null && (route.startsWith("/char/") && linkArgument(route,"session") == null ||
                route.startsWith("/chars/new") || route.startsWith("/maps/editor"))
        }
        sequence++
        onLeave = null
        cancelAuth()
        register = false
        creatingSession = false
        picker = false
        report = false
        search = false
        settings = false
        preview = null
        catalogueQuery = null
        collectionTitle = null
        start = startPage(id != null)
        stack.clear()
        stack.add(start)
        if (publicMap == null) replaceAddress(start)
        else stack.add(publicMap)
        if (resume != null) {
            interrupted = previous to resume
            login()
        }
    }

    private fun startPage(signedIn: Boolean) = if (signedIn) "/chars" else "/handbook"

    /** The first frame can already have a verified owner before resolveOwner updates history. */
    internal fun displayPath(state:AccountState):String =
        if (current=="/" && !state.checking) startPage(state.user!=null) else current

    internal fun setStartPage(signedIn: Boolean) {
        val next = startPage(signedIn)
        if (next == start) return
        val before = current
        start = next
        stack[0] = next
        val duplicate = stack.lastIndexOf(next)
        // Replay a visit to home like accept(): it ends the preceding history.
        if (duplicate > 0) stack.removeRange(0, duplicate)
        if (current != before) replaceAddress(current)
    }

    private fun move(route:String,external:Boolean=false,replaceTop:Boolean=false) {
        val safe = (appPath(route) ?: "/").let { if (it == "/") start else it }
        search=false
        if (safe==current) return
        val before=current
        val ticket=++sequence
        val listener=onLeave
        if (listener!=null && listener {
            if (sequence==ticket && before==current && listener===onLeave) {
                accept(safe,replaceTop)
                if (external || replaceTop) replaceAddress(current) else publish(current)
            }
        }) {
            // The browser has changed its address already. Keep the permalink
            // and the actual editor in sync while confirmation is pending.
            if (external && before==current) replaceAddress(current)
            return
        }
        accept(safe,replaceTop)
        if (!external) { if (replaceTop) replaceAddress(current) else publish(current) }
    }

    private fun accept(safe:String,replaceTop:Boolean) {
        onLeave=null
        // A confirmed navigation supersedes a pending return from expired authentication.
        // Leave the form open only if the new page also requires sign-in.
        if (interrupted != null || (auth && privateRoute(current))) {
            interrupted = null
            if (!privateRoute(safe)) cancelAuth()
        }
        if (safe != current && current.startsWith("/chars/new")) guestWizard = null
        if (current == "/chars/preview" && safe != "/chars/preview") preview = null
        if (canGoBack && (replaceTop || (safe.startsWith("/char/") && safe.pageKey==current.pageKey)))
            stack.removeAt(stack.lastIndex)
        val index = stack.lastIndexOf(safe)
        if (index >= 0) {
            while (stack.size > index + 1) stack.removeAt(stack.lastIndex)
        } else {
            if (stack.size >= 64) stack.removeAt(1)
            stack.add(safe)
        }
    }

    /** Cold and warm starts use the same path allowlist on Android and iOS. */
    fun openLink(address: String): Boolean {
        val url = when {
            address.startsWith("dndshare-preview://open/") -> address.removePrefix("dndshare-preview://open")
            else -> sitePath(address) ?: return false
        }
        val destination = appPath(url) ?: return false
        if (destination=="/chars/preview" || destination.substringBefore('?') in setOf("/char/preview","/char/preview/print")) return false
        restore(destination)
        return true
    }

    internal var replaceAddress: (String) -> Unit = publish

    /** Working inside one GM session updates its permalink without adding
     * an Android Back entry per keystroke or recreating the open desk. */
    internal fun sessionView(session:String,query:String) {
        val path="/sessions/$session"
        if (current.pageKey!=path) return
        val safe=appPath(path+query) ?: return
        if (safe==current || safe.pageKey!=path) return
        stack[stack.lastIndex]=safe
        replaceAddress(safe)
    }

    internal fun printSheet() {
        val path = current.substringBefore('?')
        if (path.startsWith("/char/") && !path.endsWith("/print")) go("$path/print")
    }

    /** Replace a section within a sheet. The active session is part of its identity. */
    internal fun sheetSection(id:String,tab:String?) {
        val path="/char/$id"
        if (current.substringBefore('?')!=path || tab!=null && tab !in linkedSheetTabs) return
        val params=listOfNotNull(tab?.let { "tab=$it" },linkArgument(current,"session")?.let { "session=$it" })
        val next=path+if (params.isEmpty()) "" else "?"+params.joinToString("&")
        if (next==current || next.pageKey!=current.pageKey || appPath(next)!=next) return
        stack[stack.lastIndex]=next
        replaceAddress(next)
    }

    internal fun createdCharacter(uuid: String) {
        if (current.startsWith("/join/") && current.endsWith("?create=1"))
            replace(current.substringBefore('?')+"?character="+uuid)
        else go("/char/$uuid")
    }

    /** Remove inaccessible history entries together, including deep links restored by Back. */
    internal fun restrictAdministration(admin:Boolean, reviewer:Boolean) {
        if (admin) return
        val reports="/admin?tab=error-reports"
        val previous=current
        val inside=previous.substringBefore('?')=="/admin"
        if (inside) {
            sequence++
            onLeave=null
        }
        stack.removeAll { it.substringBefore('?')=="/admin" && (!reviewer || it!=reports) }
        if (inside && reviewer && current!=reports) {
            stack.remove(reports)
            stack.add(reports)
        }
        if (current!=previous) replaceAddress(current)
    }

    fun go(path:String)=move(path)
    internal fun replace(path:String)=move(path,replaceTop=true)

    fun back() {
        if (report) { report = false; return }
        // A direct link or reload has no list entry on the stack. Close the
        // selected record before leaving the filtered collection or dictionary.
        val list = current.pageKey
        if (current.startsWith("/handbook/") && list != current) replace(list)
        else if (canGoBack) move(stack[stack.lastIndex-1])
    }

    fun login(registration: Boolean = false) {
        register = registration
        auth = true
    }
}

internal val LocalNav = staticCompositionLocalOf<Navigation> { error("Навигация недоступна") }
internal val LocalSpace = staticCompositionLocalOf<Workspace> { error("Рабочая область недоступна") }
internal val LocalEdition = staticCompositionLocalOf<GameContext?> { null }

internal fun GameSource.context(version: Edition) = GameContext(id, name, version.id, version.version)

internal fun List<GameSource>.preferred(saved: GameContext?): GameContext? {
    for (source in this) {
        val match = source.versions.firstOrNull { it.id == saved?.sourceVersionId }
        if (match != null) return source.context(match)
    }
    val first = firstOrNull { it.name == "DND5e" && it.versions.isNotEmpty() }
        ?: firstOrNull { it.versions.isNotEmpty() } ?: return saved
    return first.context(first.versions.firstOrNull { it.version == "2014" } ?: first.versions.first())
}

internal fun GameContext.caption() = listOf(if (sourceName == "DND5e") "D&D 5e" else sourceName, version).filter(String::isNotBlank).joinToString(" · ")

internal fun privateRoute(route: String) = route.substringBeforeLast('/', route).let {
    route.substringBefore('?') in setOf("/account", "/sessions", "/maps", "/maps/editor", "/chars", "/music", "/admin") ||
        it in setOf("/sessions", "/maps/editor", "/join")
}
