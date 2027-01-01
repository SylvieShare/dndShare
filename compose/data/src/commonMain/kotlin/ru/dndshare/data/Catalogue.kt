package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*
import kotlin.time.Clock
import kotlin.uuid.Uuid

@Serializable
data class Index(val types: List<ItemType>, val dictionaries: List<SuggestType>, val books: List<Book>)

private fun CatalogueScope.parameters(): String = buildString {
    books?.let {
        require(it.all { id -> id > 0 })
        append("&contentSourceIds=" + it.sorted().joinToString(","))
    }
    if (allowLegacy) append("&allowLegacy=true")
}

@Serializable
data class Library(val metadata: HandbookMetadata, val entries: Map<Long, CatalogueItem>) {
    fun filter(edition: Long, type: Long?, term: String, book: Long? = null,
               books:Set<Long> = emptySet(),filters:JsonObject=JsonObject(emptyMap()),
                     sources:CatalogueScope = CatalogueScope()): List<CatalogueItem> =
        matching(edition,type,term,sources.narrow(if (book == null) books else setOf(book)),filters).sortedWith(catalogueOrder).toList()

    /** The header shows the first eight search-multi results, personal items first. */
    fun quickItems(edition: Long, term: String): List<CatalogueItem> {
        if (term.trim().length < 2) return emptyList()
        val types = metadata.types.mapTo(mutableSetOf()) { it.id }
        return matching(edition,null,term,CatalogueScope(),JsonObject(emptyMap()))
            .filter { it.typeId in types }
            .sortedWith(compareBy<CatalogueItem>({ it.userId == null }, { it.id }))
            .take(8).toList()
    }

    private fun matching(edition: Long, type: Long?, term: String, sources: CatalogueScope,
                         filters: JsonObject): Sequence<CatalogueItem> {
        val query = term.searchKey()
        val fields = filters.fieldFilters()
        return entries.values.asSequence().filter { item ->
            (type == null || item.typeId == type) && sources.accepts(item, edition) &&
                fields.all { it.matches(item, entries) } &&
                (query.isBlank() || item.name.searchKey().contains(query) || item.nameEn.orEmpty().searchKey().contains(query))
        }
    }
}

@Serializable
private data class Snapshot(
    val cursor: String,
    val blocks: List<String>,
    val metadata: HandbookMetadata,
    val checkedAt: Long? = null,
)

@Serializable
private data class Progress(val base: String?, val cursor: String, val pages: List<String>)

private class IncompleteLibrary : Problem(0, "Локальный справочник неполон. Нужна повторная загрузка.")

// Only decode errors in this disposable cache can trigger a rebuild. A storage,
// cancellation or account error must propagate without replacing the snapshot.
private inline fun <reified T> cachedRecord(raw: String?): T? = try {
    raw?.let { WireJson.decodeFromString<T>(it) }
} catch (_: kotlinx.serialization.SerializationException) {
    null
}

private fun String.isCachePart(prefix: String) =
    startsWith(prefix) && Uuid.parseOrNull(removePrefix(prefix)) != null

private fun snapshot(source: Long, raw: String?) = cachedRecord<Snapshot>(raw)?.takeIf { data ->
    data.blocks.all { it.isCachePart("library:$source:block:") }
}

private inline fun <reified T> JsonObject.items(field: String = "items"): List<T> =
    WireJson.decodeFromJsonElement(getValue(field))

private const val HANDBOOK_CHECK_INTERVAL_MS = 5 * 60_000L

class Catalogue internal constructor(
    private val http: Transport,
    private val local: LocalStore,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val syncLock = Mutex()
    private val snapshotLock = Mutex()
    private val recent = MutableStateFlow<Pair<Snapshot, Library>?>(null)
    private val updated = MutableStateFlow(0)
    val revision: kotlinx.coroutines.flow.StateFlow<Int> get() = updated
    private val stale = MutableStateFlow(emptySet<Long>())
    private val published = MutableStateFlow(emptyMap<Long,Long>())

    /** Changes since the caller started reading, including a commit before collection begins.
     * Failed refreshes, staging pages and changes to other game systems are not publications. */
    fun snapshotChanges(source: Long): Flow<Long> {
        val initial = published.value[source] ?: 0L
        return published.map { it[source] ?: 0L }.distinctUntilChanged().filter { it != initial }
    }

    // Always retain the last complete offline snapshot if a refresh after a successful write fails.
    suspend fun refreshAfterEdit(source: Long) = syncLock.withLock {
        try {
            val before = local.read("library:$source")
            if (before != null) syncLocked(source, before, notify = false)
        } catch (e: Exception) {
            e.explanation()
            stale.update { it + source }
        }
        updated.update { it + 1 }
    }

    fun needsRefresh(source: Long) = source in stale.value


    private val iconLock=Mutex()
    private var loadedIcons:List<JsonObject>?=null

    suspend fun inventoryIcons():List<JsonObject> = iconLock.withLock {
        loadedIcons?.let { return@withLock it }
        val cache="inventory-icon-presets"
        val rows=try {
            http.json("/inventory/icon-presets")["presets"].arrayValue().filterIsInstance<JsonObject>()
                .filter { it.text("purpose") in setOf("item","empty_cell") && it["id"].referenceId()!=null && it.text("imageUrl").isNotBlank() }
        } catch(e:Problem) {
            if(e.status==0 || e.status>=500) local.record<List<JsonObject>>(cache)?.let { return@withLock it }
            throw e
        }
        local.cacheResponse(cache,rows)
        loadedIcons=rows
        rows
    }

    private fun GameContext.scope() = "sourceId=$sourceId&sourceVersionId=$sourceVersionId"

    suspend fun index(context: GameContext): Index = coroutineScope {
        val cached = localIndex(context)
        suspend fun <T> secondary(previous: List<T>?, load: suspend () -> List<T>): List<T> = try {
            load()
        } catch (failure: Problem) {
            if (failure.status != 0 && failure.status !in 500..599) throw failure
            previous.orEmpty()
        }
        val group = async { http.json("/item-types?" + context.scope()).items<ItemType>("types") }
        val dictionaries = async { secondary(cached?.dictionaries) {
            http.json("/suggest/types?sourceId=" + context.sourceId).items<SuggestType>()
        } }
        val books = async { secondary(cached?.books) {
            http.json("/content-sources?" + context.scope()).items<Book>("sources")
        } }
        val result = Index(group.await(), dictionaries.await(), books.await())
        local.cacheResponse("index:" + context.sourceVersionId, result)
        result
    }

    suspend fun cachedRed(): List<CatalogueItem>? = local.record("red:catalogue")
    suspend fun red(): List<CatalogueItem> {
        val result = http.json("/cyberpunk-red/catalogue").items<CatalogueItem>().filterNot { it.hidden }
        local.cacheResponse("red:catalogue", result)
        return result
    }

    suspend fun selectedBooks(edition: Long, available: Set<Long>? = null, prior: PriorPreferences? = null): Set<Long> {
        val key = "handbook:books:$edition"
        val inherited = if (available == null) emptySet() else prior?.books.orEmpty().intersect(available)
        val saved = local.record<Set<Long>>(key)
        if (saved == null && inherited.isNotEmpty() && local.replace(key,null,WireJson.encodeToString(inherited))) return inherited
        val current = saved ?: if (inherited.isNotEmpty()) local.record<Set<Long>>(key) else null
        return current.orEmpty().filterTo(linkedSetOf()) { it > 0 && (available == null || it in available) }
    }

    suspend fun saveBooks(edition: Long, books: Set<Long>) {
        require(edition > 0 && books.all { it > 0 })
        local.cache("handbook:books:$edition", books)
    }

    suspend fun cachedIndex(edition: Long): Index? = local.record("index:$edition")

    private suspend fun downloadedMetadata(source: Long): HandbookMetadata? =
        snapshot(source, local.read("library:$source"))?.metadata

    suspend fun dictionaryIconUrls(sources: List<Long>): List<String> {
        val metadata = sources.mapNotNull { downloadedMetadata(it) }
        val stats = metadata.flatMap { it.suggests["16"].orEmpty() }
        val words = metadata.flatMap { it.suggests.values.flatten() }
        val sections = metadata.flatMap { it.suggestTypes }.mapNotNull { it.iconImageUrl }
        return ((stats + words).mapNotNull { it.iconImageUrl } + sections).distinct()
    }

    suspend fun localIndex(context: GameContext): Index? =
        downloadedMetadata(context.sourceId)?.let {
            Index(it.types, it.suggestTypes, it.books)
        } ?: cachedIndex(context.sourceVersionId)

    private fun notDownloaded(): Nothing = throw Problem(0, "Эти данные пока не сохранены на устройстве.")

    suspend fun handbookIndex(context: GameContext, localOnly:Boolean=false): Index {
        if (localOnly) return localIndex(context) ?: notDownloaded()
        return try {
            index(context)
        } catch (failure: Problem) {
            if (failure.status != 0 && failure.status !in 500..599) throw failure
            localIndex(context) ?: throw failure
        }
    }

    /** Read only from the caller's source-scoped snapshot when the app is disconnected.
     * Live editors still use item() to revalidate before a write. */
    suspend fun handbookItem(id:Long, source:Long?, library:Library?, localOnly:Boolean):CatalogueItem {
        if (localOnly || source==null || !needsRefresh(source)) library?.entries?.get(id)?.let { return it }
        if (localOnly) notDownloaded()
        return item(id)
    }

    suspend fun searchWords(context: GameContext,term: String): List<Suggest> {
        val query = term.trim()
        if (query.length !in 2..120) return emptyList()
        return http.json("/suggest/search?q="+encode(query)+"&limit=12&sourceId="+context.sourceId)
            .items<Suggest>().take(8)
    }

    /** A copied link may refer to a section from another game system. */
    suspend fun downloadedSourceForType(type:Long,sources:List<Long>):Long? =
        sources.distinct().filter { source -> downloadedMetadata(source)?.types?.any { it.id==type }==true }.singleOrNull()

    suspend fun sourceForType(type:Long):Long? {
        require(type>0)
        return http.json("/item-types")["types"].arrayValue().filterIsInstance<JsonObject>()
            .firstOrNull { it["id"].referenceId()==type }?.get("sourceId").referenceId()
    }

    suspend fun dictionary(type: Long): List<Suggest> =
        http.json("/suggest/$type").items<Suggest>().also { local.cacheResponse("dict:$type", it) }

    private suspend fun downloadedDictionary(source: Long, type: Long): List<Suggest>? {
        val metadata = downloadedMetadata(source) ?: return null
        return metadata.suggests[type.toString()]
            ?: if (metadata.suggestTypes.any { it.id == type }) emptyList() else null
    }

    suspend fun cachedDictionary(source: Long, type: Long): List<Suggest>? =
        downloadedDictionary(source, type) ?: local.record("dict:$type")

    suspend fun handbookDictionary(source: Long, type: Long, localOnly:Boolean=false): List<Suggest> {
        if (localOnly) return cachedDictionary(source,type) ?: notDownloaded()
        val downloaded = downloadedDictionary(source, type)
        if (downloaded != null && !needsRefresh(source)) return downloaded
        return try {
            dictionary(type)
        } catch (failure: Problem) {
            if (failure.status != 0 && failure.status !in 500..599) throw failure
            downloaded ?: local.record<List<Suggest>>("dict:$type") ?: throw failure
        }
    }

    suspend fun page(context: GameContext, type: Long?, term: String, book: Long?, offset: Int, limit: Int = 40,
                     books:Set<Long> = emptySet(),filters:JsonObject=JsonObject(emptyMap()),
                     sources:CatalogueScope = CatalogueScope()): List<CatalogueItem> {
        val q = encode(term.trim())
        val selected=if (book==null) books else setOf(book)
        require(selected.all { it>0 })
        val filter=buildString {
            append(sources.narrow(selected).parameters())
            if(filters.isNotEmpty()) append("&filters="+encode(filters.toString()))
        }
        val scope = context.scope() + filter
        val path = when {
            type == null -> {
                if (q.isEmpty()) return emptyList()
                val ids = (cachedIndex(context.sourceVersionId) ?: index(context)).types.joinToString(",") { it.id.toString() }
                "/items/search-multi?typeIds=$ids&q=$q&$scope"
            }
            q.isEmpty() -> "/items?typeId=$type&$scope"
            else -> "/items/search?typeId=$type&q=$q&$scope"
        }
        val result = http.json("$path&limit=$limit&offset=$offset").items<CatalogueItem>()
        return if (type == null) result.drop(offset).take(limit) else result
    }

    private val sheetReferenceKeys=setOf("id","item_id","class_item_id","effect_id","magic_item_id",
        "armor_base_item_id","weapon_base_item_id","base_item_id")

    fun referenceIds(document: JsonObject): Set<Long> {
        val ids = mutableSetOf<Long>()
        fun walk(value: JsonElement) {
            when (value) {
                is JsonArray -> value.forEach(::walk)
                is JsonObject -> value.forEach { (key, child) ->
                    if (key in sheetReferenceKeys) {
                        (child as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }?.let(ids::add)
                    }
                    walk(child)
                }
                else -> Unit
            }
        }
        walk(document)
        return ids
    }

    suspend fun references(document: JsonObject) = itemsByIds(referenceIds(document))

    /** A sheet without a local handbook still needs the definitions behind
     * its selected equipment and linked effects. Do not follow arbitrary IDs
     * from dictionary values or traverse an unbounded chain of effects. */
    suspend fun sheetItems(ids:Set<Long>):Map<Long,CatalogueItem> {
        val result=itemsByIds(ids).toMutableMap()
        val seen=ids.toMutableSet()
        var layer=result.values.toList()
        repeat(2) {
            val next=buildSet<Long> {
                fun include(raw:JsonElement?) {
                    raw.referenceId()?.takeIf { it>0 && it !in seen }?.let { add(it) }
                }
                for (item in layer) {
                    if (item.typeId==15L) include(item.data["on_end_effect"])
                    if (item.typeId==19L) for (kind in MagicEquipmentKind.entries)
                        include(item.data[kind.field].objectValue()["base_item_id"])
                    for (link in statusEffectLinks(item)) include(link["effect_id"])
                }
            }
            if (next.isEmpty()) return result
            seen+=next
            val loaded=itemsByIds(next)
            result+=loaded
            layer=loaded.values.toList()
        }
        return result
    }

    suspend fun itemsByIds(ids: Set<Long>): Map<Long, CatalogueItem> {
        require(ids.all { it > 0 })
        return ids.chunked(80).flatMap { batch ->
            http.json("/items/by-ids?ids=" + batch.joinToString(",")).items<CatalogueItem>()
        }.filter { it.id in ids }.associateBy { it.id }
    }

    suspend fun suggestions(types: Set<Long>): Map<String, List<Suggest>> {
        require(types.all { it > 0 })
        val result = mutableMapOf<String, List<Suggest>>()
        for (batch in types.chunked(60)) {
            val reply = http.json("/suggest/batch?typeIds=" + batch.joinToString(","))
            val values = WireJson.decodeFromJsonElement<Map<String, List<Suggest>>>(reply.getValue("items"))
            for (type in batch) {
                val list = values[type.toString()] ?: continue
                result[type.toString()] = list.filter { it.typeId == type }
            }
        }
        return result
    }

    suspend fun ruleReferences(kind:String,query:String,source:Long,exclude:Long,offset:Int):List<JsonObject> {
        require(kind in setOf("status","resource_pool","choice","resource","counter","widget") && source>=0 && exclude>=0 && offset>=0)
        return http.json("/items/rule-references?kind=$kind&q="+encode(query.trim())+
            "&excludeItemId=$exclude&itemId=$source&limit=40&offset=$offset")["references"].arrayValue().filterIsInstance<JsonObject>()
    }

    suspend fun item(id: Long): CatalogueItem =
        http.json("/items/by-ids?ids=$id").items<CatalogueItem>().singleOrNull { it.id == id }
            ?: throw Problem(404, "Запись не найдена.")

    suspend fun families(context: GameContext, types: Set<Long>, sources: CatalogueScope = CatalogueScope()): List<CatalogueItem> = coroutineScope {
        val permits = Semaphore(3)
        types.map { id ->
            async {
                permits.withPermit {
                    buildList {
                        do {
                            val page = page(context, id, "", null, size, 250, sources = sources)
                            addAll(page)
                        } while (page.size == 250)
                    }
                }
            }
        }.awaitAll().flatten()
    }

    suspend fun metadata(context: GameContext): HandbookMetadata {
        val index = cachedIndex(context.sourceVersionId) ?: index(context)
        val entries = suggestions(index.dictionaries.map { it.id }.toSet())
        return HandbookMetadata(index.types, index.dictionaries, entries, index.books)
    }

    suspend fun offline(source: Long): Library? = snapshotLock.withLock {
        val key = "library:$source"
        var raw = local.read(key) ?: return@withLock null
        // Another tab may have replaced the snapshot and retired its blocks during this read.
        repeat(2) { attempt ->
            try {
                val snapshot = snapshot(source, raw) ?: throw IncompleteLibrary()
                return@withLock load(snapshot).also { recent.value = snapshot to it }
            } catch (failure: IncompleteLibrary) {
                val fresh = local.read(key) ?: return@withLock null
                if (attempt > 0 || raw == fresh) {
                    stale.update { it + source }
                    throw failure
                }
                raw = fresh
            }
        }
        error("Нет локальной версии")
    }

    private suspend fun load(snapshot: Snapshot): Library {
        val last = recent.value
        if (last?.first == snapshot) return last.second
        val result = mutableMapOf<Long, CatalogueItem>()
        // Keep storage and owner checks ordered. Decode a bounded batch while reading
        // the next block, then merge in storage order, even on a multi-core device.
        for (batch in snapshot.blocks.chunked(3)) coroutineScope {
            val decoded = batch.map { block ->
                val raw = local.read(block) ?: throw IncompleteLibrary()
                async(Dispatchers.Default) {
                    cachedRecord<List<CatalogueItem>>(raw)?.takeIf { it.isNotEmpty() } ?: throw IncompleteLibrary()
                }
            }
            for (rows in decoded.awaitAll()) rows.forEach { result[it.id] = it }
        }
        return Library(snapshot.metadata, result)
    }

    /** Return the time remaining until this source needs another check. */
    suspend fun refreshIfDue(source: Long): Long = syncLock.withLock {
        val before = local.read("library:$source")
        val previous = snapshot(source, before)
        val age = previous?.checkedAt?.let { now() - it }
        if (age != null && age in 0 until HANDBOOK_CHECK_INTERVAL_MS && !needsRefresh(source)) {
            return@withLock HANDBOOK_CHECK_INTERVAL_MS - age
        }
        syncLocked(source, before)
        HANDBOOK_CHECK_INTERVAL_MS
    }

    suspend fun sync(source: Long, progress: (Int) -> Unit = {}): Library = syncLock.withLock {
        syncLocked(source, local.read("library:$source"), progress)
    }

    private suspend fun assemble(previous: Snapshot?, pages: List<String>, last: SyncPage): Pair<Library?, Library> {
        val base = if (last.full) null else snapshotLock.withLock { load(previous ?: throw IncompleteLibrary()) }
        val rows = base?.entries.orEmpty().toMutableMap()
        var metadata = base?.metadata
        fun apply(delta: SyncPage) {
            if (delta.protocol != 1 || delta.full != last.full) throw IncompleteLibrary()
            delta.metadata?.let { metadata = it }
            for (entry in delta.entries) {
                if (entry.deleted) rows.remove(entry.id)
                else rows[entry.id] = entry.item?.takeIf { it.id == entry.id } ?: throw IncompleteLibrary()
            }
        }
        for (id in pages) apply(cachedRecord<SyncPage>(local.read(id)) ?: throw IncompleteLibrary())
        apply(last)
        val visible = requireNotNull(last.visibleIds).toSet()
        rows.keys.retainAll(visible)
        if (rows.size != visible.size) throw IncompleteLibrary()
        return base to Library(metadata ?: throw IncompleteLibrary(), rows)
    }

    private suspend fun commitPair(first: LocalChange, second: LocalChange, checks: Map<String,String?> = emptyMap()) {
        if (!local.replacePair(first,second,checks)) throw Problem(409,"Справочник изменился в другом окне.")
    }

    // Only UUIDs allocated by this attempt are eligible for cleanup. A cancelled
    // write may already have committed, so consult the durable pointer first.
    private suspend fun <T> writing(pointer: String, operation: suspend (MutableList<String>) -> T): T {
        val created = mutableListOf<String>()
        try {
            return operation(created)
        } catch (failure: Exception) {
            if (created.isNotEmpty()) withContext(NonCancellable) {
                try {
                    val current = local.read(pointer)
                    for (id in created) if (current?.contains(id) != true) local.clear(id)
                } catch (cleanup: Exception) {
                    failure.addSuppressed(cleanup)
                }
            }
            throw failure
        }
    }

    /** Immutable pages are written first. A single conditional head swap makes the new snapshot visible. */
    private suspend fun syncLocked(
        source: Long,
        before: String?,
        progress: (Int) -> Unit = {},
        notify: Boolean = true,
    ): Library {
        val head = "library:$source"
        val previous = snapshot(source, before)
        val staging = "$head:progress"
        var checkpoint = local.read(staging)
        val pending = cachedRecord<Progress>(checkpoint)?.takeIf { saved ->
            saved.base == previous?.cursor && saved.pages.isNotEmpty() &&
                saved.pages.all { it.isCachePart("$head:page:") }
        }
        val pages = pending?.pages.orEmpty().toMutableList()
        var cursor = pending?.cursor ?: previous?.cursor
        var reset = false
        var count = 0
        suspend fun restart() {
            reset = true
            cursor = null
            count = 0
            commitPair(LocalChange(staging, checkpoint, null), LocalChange(head, before, before))
            checkpoint = null
            pages.forEach { local.clear(it) }
            pages.clear()
        }
        while (true) {
            val path = "/handbook/sync?sourceId=$source&limit=100" + (cursor?.let { "&cursor=" + encode(it) } ?: "")
            val page = try { http.get<SyncPage>(path) } catch (failure: Problem) {
                if (failure.status != 409 || reset) throw failure
                restart()
                continue
            }
            require(page.protocol == 1)
            count += page.entries.size
            progress(count)
            if (!page.hasMore) {
                val (previousLibrary, library) = try {
                    assemble(previous, pages, page)
                } catch (failure: IncompleteLibrary) {
                    if (reset || cursor == null) throw failure
                    restart()
                    continue
                }
                val rows = library.entries
                val entriesChanged = previousLibrary?.entries != rows
                val next = writing(head) { created ->
                    if (entriesChanged) for (chunk in rows.values.chunked(60)) {
                        val id = "$head:block:" + Uuid.random()
                        created.add(id)
                        local.commit(id, null, WireJson.encodeToString(chunk))
                    }
                    val blocks = if (entriesChanged) created else requireNotNull(previous).blocks
                    val snapshot = Snapshot(requireNotNull(page.cursor), blocks, library.metadata, now())
                    snapshotLock.withLock {
                        commitPair(LocalChange(head, before, WireJson.encodeToString(snapshot)),
                            LocalChange(staging, checkpoint, null))
                        recent.value = snapshot to library
                    }
                    snapshot
                }
                val wasStale = needsRefresh(source)
                stale.update { it - source }
                if (entriesChanged || previousLibrary?.metadata != next.metadata || wasStale) {
                    published.update { it + (source to ((it[source] ?: 0L) + 1L)) }
                    if (notify) updated.update { it + 1 }
                }
                val retired = if (entriesChanged) previous?.blocks.orEmpty() else emptyList()
                (retired + pages).forEach { local.clear(it) }
                return library
            }
            val nextCursor = requireNotNull(page.nextCursor)
            require(nextCursor != cursor)
            val id = "$head:page:" + Uuid.random()
            pages.add(id)
            val next = WireJson.encodeToString(Progress(previous?.cursor, nextCursor, pages))
            writing(staging) { created ->
                created.add(id)
                commitPair(LocalChange(id, null, WireJson.encodeToString(page)),
                    LocalChange(staging, checkpoint, next), mapOf(head to before))
            }
            checkpoint = next
            cursor = nextCursor
        }
        error("Нет последней страницы")
    }
}
