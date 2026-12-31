package ru.dndshare.preview

import ru.dndshare.data.*

private val id = Regex("[a-zA-Z0-9_-]{1,128}")
private val pages = setOf(
    "/", "/chars", "/chars/new", "/chars/preview", "/sessions", "/maps", "/maps/editor", "/music", "/account", "/admin",
    "/search", "/handbook", "/handbook/objects", "/handbook/dictionary", "/rules",
)
private val identifiers = setOf("char", "join", "sessions", "screen", "map-screen")

private val appHosts=setOf("dndshare.ru","www.dndshare.ru","new.dndshare.ru")

/** Only the local destination is consumed. HTTP links never change the HTTPS API origin. */
internal fun sitePath(input:String):String? {
    if (input.length>1024 || input.any { it.isISOControl() || it=='\\' }) return null
    if (!input.startsWith("https://") && !input.startsWith("http://")) return null
    val address=input.substringAfter("://")
    if (address.substringBefore('/').lowercase() !in appHosts || '/' !in address) return null
    return "/"+address.substringAfter('/')
}

/** Translate Vue links to the same canonical paths as in-app navigation. Never turn a URL into an API path. */
internal fun appPath(input: String): String? {
    if (input.length > 1024 || input.any { it.isISOControl() || it == '\\' }) return null
    val raw = if (input.startsWith("/") || input.startsWith("#/")) input else sitePath(input) ?: return null
    // Older browser builds appended #/… to the current Vue permalink.
    // Validate both routes, but never reinterpret a second fragment as navigation.
    val fragment = raw.substringAfter('#', "")
    val destination = if (fragment.startsWith('/')) {
        val base = raw.substringBefore('#')
        if (base.isNotEmpty() && appPath(base) == null) return null
        if (fragment.substringAfter('#', "").startsWith('/')) return null
        fragment
    } else raw
    if (destination.startsWith("//")) return null
    val link = destination.substringBefore('#')
    val anchor = destination.substringAfter('#', "").takeIf(id::matches)?.let { "#$it" }.orEmpty()
    val path = link.substringBefore('?').removeSuffix("/").ifEmpty { "/" }
    if (!path.startsWith('/') || path.contains("//")) return null
    if (path == "/index.html") return "/"
    // Vue encodes query values. Decode once, then apply the same token allowlist.
    fun argument(name: String): String? = linkArgument(link, name)?.takeIf(id::matches)
    fun positive(name: String) = argument(name)?.toLongOrNull()?.takeIf { it > 0 }
    val parts = path.drop(1).split('/')
    if (parts.size == 2 && parts.first() == "sessions" && id.matches(parts.last())) {
        val requested = positive("occurrence")
        val view=argument("view")
        val section=worldKinds.firstOrNull { it.endpoint==view }
        if (section!=null) {
            val name=section.relationKey
            return path+"?view="+section.endpoint+(positive(name)?.let { "&$name=$it" } ?: "")
        }
        if (view=="events") return "$path?view=events"+(positive("event")?.let { "&event=$it" } ?: "")
        if (view in setOf("story","maps","globalMaps","settings","music","combat")) return "$path?view=$view"
        if (requested != null || view in setOf("journal","schedule"))
            return path + "?view=journal" + (requested?.let { "&occurrence=$it" } ?: "")
    }
    if (path == "/admin") {
        val tab = argument("tab")
        return if (ru.dndshare.data.AdminSection.entries.any { it.route == tab }) "/admin?tab=$tab" else path
    }
    if (path == "/chars/new") {
        val system = argument("system")
        if (system in setOf("dnd5e", "cyberpunk-red", "vtm-v20")) return "/chars/new/$system"
    }
    if (path in setOf("/chars/new/dnd5e", "/chars/new/cyberpunk-red", "/chars/new/vtm-v20")) return path
    if (path == "/maps/editor") return argument("id")?.let { "/maps/editor/$it" }
        ?: argument("copy")?.let { "/maps/editor?copy=$it" } ?: path
    if (parts.size==2 && parts.first()=="char" && id.matches(parts.last())) {
        val fields=buildList {
            argument("tab")?.takeIf { it in linkedSheetTabs }?.let { add("tab=$it") }
            argument("session")?.let { add("session=$it") }
        }
        return path+if (fields.isEmpty()) "" else "?"+fields.joinToString("&")
    }
    if (path=="/search") return cataloguePath(link,path)
    if (path == "/handbook/rules") return "/rules/dnd5e/2014" + anchor
    if (path == "/handbook" || path == "/handbook/objects" || path == "/handbook/dictionary") {
        val type = positive("type")
        val item = positive("item")
        if (path == "/handbook/dictionary") {
            if (type == null) return path
            return "/handbook/dictionary/$type" + (item?.let { "/$it" } ?: "")
        }
        if (type!=null && item!=null && path=="/handbook/objects")
            return cataloguePath(link,"/handbook/objects/$type")
        if (item != null) return itemAddress(item,positive("sourceVersionId"))
        if (type != null) return cataloguePath(link,"/handbook/objects/$type")
        if (linkArgument(link,"q")!=null) return cataloguePath(link,"/search")
        if (path == "/handbook") positive("sourceVersionId")?.let { return "/handbook?sourceVersionId=$it" }
    }
    if (parts.size == 2 && parts.first()=="join" && id.matches(parts.last())) {
        if (argument("create")=="1") return "$path?create=1"
        return path + (argument("character")?.let { "?character=$it" } ?: "")
    }
    if (path in pages) return path
    if (!parts.all { id.matches(it) }) return null
    if (parts.size == 2 && parts.first() in identifiers) return path
    if (parts.size == 3 && parts.first() == "char" && parts.last() == "print") return path
    if (parts.size == 3 && path.startsWith("/maps/editor/")) return path
    if (parts.size == 3 && path.startsWith("/handbook/rules/")) return "/rules/dnd5e/2014/" + parts.last() + anchor
    if (parts.first() == "handbook" && parts.size in 3..4) {
        if (parts[1] !in setOf("item", "objects", "dictionary")) return null
        if (parts.size == 4 && parts[1] != "dictionary") return null
        if (!parts.drop(2).all { (it.toLongOrNull() ?: 0)>0 }) return null
        if(parts[1]=="item") return itemAddress(parts.last().toLong(),positive("sourceVersionId"))
        return if (parts[1]=="objects") cataloguePath(link,path) else path
    }
    if (parts.first() == "rules") return when (parts.size) {
        2 -> "/rules/dnd5e/2014/" + parts.last() + anchor
        3 -> path + anchor
        4 -> (path + anchor).takeIf { it.startsWith("/rules/dnd5e/2014/") }
        else -> null
    }
    return null
}

internal val String.pageKey get()=when {
    startsWith("/sessions/") -> substringBefore('?')
    startsWith("/char/") -> substringBefore('?')+(linkArgument(this,"session")?.let { "?session=$it" } ?: "")
    startsWith("/handbook/objects/") -> withoutSelection()
    startsWith("/handbook/dictionary/") -> "/handbook/dictionary/"+removePrefix("/handbook/dictionary/").substringBefore('/')
    else -> this
}

internal fun WorldBookmark.atAddress(path:String):WorldBookmark {
    val view=path.substringAfter("?view=","").substringBefore('&')
    if (view.isBlank()) return this
    val kind=worldKinds.firstOrNull { it.endpoint==view } ?: return select(null)
    val id=path.substringAfter("&"+kind.relationKey+"=","").toLongOrNull()?.takeIf { it>0 }
    val ref=id?.let { WorldRef(kind,it) }
    return if (section==kind && focus==ref) this else select(kind,ref)
}

internal fun WorldBookmark.query():String {
    val kind=section ?: return ""
    return "?view="+kind.endpoint+(focus?.let { "&"+kind.relationKey+"="+it.id } ?: "")
}

internal fun String.withoutSelection():String {
    val rest=substringAfter('?',"").split('&').filter { it.isNotBlank() && !it.startsWith("item=") }
    return substringBefore('?')+if(rest.isEmpty()) "" else "?"+rest.joinToString("&")
}

internal fun invitationCode(input: String): String? {
    val value = input.trim()
    if (id.matches(value)) return value
    return appPath(value)?.substringBefore('?')?.takeIf { it.startsWith("/join/") }?.substringAfterLast('/')
}
