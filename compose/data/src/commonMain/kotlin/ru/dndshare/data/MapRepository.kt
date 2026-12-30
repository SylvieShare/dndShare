package ru.dndshare.data

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*

internal val modelUuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

data class PreviewScene(val document:JsonObject,val models:Map<String,TileModel>,val signature:String,val stored:String)

@Serializable
data class SavedMap(
    val draft: MapDraft,
    val title: String = draft.remote.text("name"),
    val sending: SheetPacket? = null,
    val conflict: Boolean = false,
) {
    val id get() = draft.remote.text("id")
    val dirty get() = draft.edits.isNotEmpty() || title != draft.remote.text("name")
    val editable get() = draft.remote["owned"] == JsonPrimitive(true) &&
        draft.remote["publishedAt"] in listOf(null, JsonNull)

    fun packet(): SheetPacket {
        require(editable && !conflict && title.isNotBlank())
        val name = title.trim()
        val edits = if (name == draft.remote.text("name")) draft.edits else
            draft.edits + SheetPatch(path = sheetPath("name"), value = JsonPrimitive(name))
        require(edits.isNotEmpty())
        return draft.packet.copy(patches = edits, mutationId = kotlin.uuid.Uuid.random().toString())
    }
}

class Maps internal constructor(private val http: Transport, private val local: LocalStore,
                                private val screens:PublicScreens=PublicScreens(http),
                                private val onQueued:()->Unit = {}) {
    private val lock = Mutex()
    private val previewLock = Mutex()
    private val queue = DocumentQueue(local, "map-drafts")
    internal suspend fun hasIndexedDrafts()=queue.ids().isNotEmpty()
    private fun path(id: String) = "/maps/" + segment(id)
    private fun key(id: String) = "map:" + segment(id)

    private fun autoKey(id:String)="map-autosave:"+segment(id)
    suspend fun autoSave(id:String)=local.read(autoKey(id))=="true"

    /** A preference on this device for this account and personal map only.
     * Enabling it cannot promote an existing private draft into a command. */
    suspend fun setAutoSave(before:SavedMap,enabled:Boolean)=lock.withLock {
        require(before.editable)
        require(!enabled || (!before.dirty && before.sending==null && !before.conflict))
        if (cached(before.id)!=before) throw Problem(409,"Карта изменилась в другом окне. Откройте её заново.")
        val key=autoKey(before.id)
        val current=local.read(key)
        local.commit(key,current,if (enabled) "true" else null)
    }

    suspend fun cachedList(group: MapGroup): List<MapSummary>? =
        if (group == MapGroup.Mine) local.record("maps:own") else null

    suspend fun list(group: MapGroup): List<MapSummary> {
        val result = http.get<List<MapSummary>>("/maps?scope=" + group.key)
        if (group == MapGroup.Mine) local.cacheResponse("maps:own", result.filter { it.owned })
        return result
    }

    // mapModelView.MarshalJSON exposes the definition as id and the persistent instance model as uuid.
    // Normalize once at the API boundary. Only uuid may enter the map document.
    private suspend fun catalogue(endpoint: String): List<TileModel> {
        return decodeModels(endpoint,http.get<JsonArray>(endpoint))
    }

    suspend fun preview(row:MapSummary):PreviewScene {
        require(row.owned)
        return previewContext(row.id)
    }

    private suspend fun previewContext(id:String):PreviewScene {
        val data=http.json(path(id)+"/preview-context")
        val signature=data.text("signature")
        if (!signature.matches(Regex("[a-f0-9]{64}"))) throw Problem(502,"Карта не содержит подписи превью.")
        val modelList=decodeModels("/maps/models",data.getValue("models").jsonArray)
        return PreviewScene(data.getValue("document").jsonObject,modelList.associateBy { it.id },signature,data.text("previewUrl"))
    }

    /** Only one hidden renderer is active per workspace. The server verifies the
     * signature again after the upload, including a change to any referenced model. */
    suspend fun updatePreview(target:PreviewTarget,photos:Photos,render:suspend (PreviewScene)->ByteArray?):String? =
        previewLock.withLock {
            suspend fun eligible():Boolean {
                val map=cached(target.id) ?: return true
                return !map.dirty && !map.conflict && map.sending==null &&
                    (map.draft.remote.text("revision").toLongOrNull() ?: 0L)<=target.revision
            }
            if (!eligible()) return@withLock null
            val data=previewContext(target.id)
            if (data.signature!=target.signature) return@withLock null
            if (data.stored.isNotBlank()) return@withLock data.stored
            val bytes=render(data) ?: return@withLock null
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!eligible()) return@withLock null
            photos.mapPreview(target.id,data.signature,bytes)
        }

    private fun decodeModels(endpoint:String,entries:JsonArray):List<TileModel> {
        val seen = mutableSetOf<String>()
        return entries.map { element ->
            val raw = element.jsonObject
            val uuid = raw.text("uuid")
            if (!modelUuid.matches(uuid) || !seen.add(uuid)) throw Problem(502,"Неизвестный формат каталога моделей.")
            val normalized=JsonObject(raw+mapOf(
                "id" to JsonPrimitive(uuid),
                "definitionId" to JsonPrimitive(raw.text("definitionId").ifBlank { raw.text("id") }),
                "lightCount" to JsonPrimitive(raw["behaviour"].objectValue()["defaultLights"].arrayValue().size)
            ))
            val model = WireJson.decodeFromJsonElement<TileModel>(normalized)
            // A public display can only request geometry under its own session code.
            val allowed = "/api$endpoint/$uuid/"
            model.copy(lodUrl = model.lodUrl?.takeIf { it.startsWith(allowed) },
                renderUrl = model.renderUrl?.takeIf { it.startsWith(allowed) },
                previewUrl = model.previewUrl?.takeIf { it.startsWith(allowed) })
        }
    }

    suspend fun personalDecals():List<DecalImage> {
        val rows=try { http.get<JsonArray>("/maps/decals") }
        catch (failure:Problem) {
            if (failure.status!=0) throw failure
            local.record<JsonArray>("maps:decals") ?: throw failure
        }
        local.cacheResponse("maps:decals",rows)
        return rows.filterIsInstance<JsonObject>().mapNotNull(::decalImage).distinctBy { it.url }
    }

    suspend fun cachedModels(): List<TileModel>? = local.record("maps:models:v2")
    suspend fun publicModels(code: String): List<TileModel> =
        screens.models(code).let { (path,entries) -> decodeModels(path,entries) }

    suspend fun models(): List<TileModel> {
        val models = catalogue("/maps/models")
        local.cacheResponse("maps:models:v2", models)
        val legacy = local.read("maps:models")
        if (legacy != null) local.replace("maps:models", legacy, null)
        return models
    }

    suspend fun create(name: String, width: Int, height: Int) =
        http.json("/maps", "POST", buildJsonObject {
            put("name", name.trim())
            put("document", newMapDocument(width, height))
        })
    suspend fun subscribe(id: String, follow: Boolean) {
        http.call("/maps/subscriptions/" + segment(id), if (follow) "PUT" else "DELETE")
    }
    private suspend fun clean(id: String): SavedMap? {
        val saved = cached(id)
        if (saved?.dirty == true || saved?.sending != null || saved?.conflict == true)
            throw Problem(409, "Сначала сохраните или сбросьте черновик карты.")
        return saved
    }
    suspend fun copy(id: String) = lock.withLock {
        clean(id)
        http.json(path(id) + "/copy", "POST")
    }
    suspend fun publish(row: MapSummary) = lock.withLock {
        require(row.owned && row.publishedAt == null && row.revision > 0)
        val draft = clean(row.id)
        http.call(path(row.id) + "/publish","POST",buildJsonObject { put("revision",row.revision) })
        forget(row.id,draft)
        val list = local.read("maps:own")
        if (list != null) local.replace("maps:own",list,null)
        Unit
    }
    suspend fun delete(row: MapSummary) = lock.withLock {
        require(row.owned && row.publishedAt == null)
        val saved = clean(row.id)
        http.call(path(row.id),"DELETE")
        forget(row.id,saved)
        val list = local.read("maps:own") ?: return@withLock
        val next = WireJson.decodeFromString<List<MapSummary>>(list).filterNot { it.id == row.id }
        local.replace("maps:own",list,WireJson.encodeToString(next))
        Unit
    }
    suspend fun rate(row: MapSummary, rating: Int) {
        require(!row.owned && row.publishedAt != null && rating in 0..5)
        val target = "/maps/ratings/" + segment(row.id)
        if (rating == 0) http.call(target,"DELETE")
        else http.call(target,"PUT",buildJsonObject { put("rating",rating) })
    }
    suspend fun display(code: String) = screens.map(code)
    suspend fun cached(id: String): SavedMap? = local.record(key(id))
    suspend fun pendingIds() = queue.ids().filterTo(mutableSetOf()) { cached(it)?.dirty == true }

    private suspend fun write(previous: SavedMap?, next: SavedMap, checks:Map<String,String?> = emptyMap()) {
        val id = next.id
        queue.commit(id, LocalChange(key(id), previous?.let { WireJson.encodeToString(it) },
            WireJson.encodeToString(next)), next.dirty, checks)
    }

    private suspend fun remote(id: String): SavedMap {
        val doc = http.json(path(id))
        require(doc.text("id") == id)
        return SavedMap(MapDraft(doc))
    }

    suspend fun published(id:String):JsonObject {
        val map=remote(id).draft.remote
        if (map["publishedAt"] in listOf(null,JsonNull)) throw Problem(404,"Публикация недоступна.")
        return map
    }

    suspend fun open(id: String): SavedMap = lock.withLock {
        val previous = cached(id)
        val fresh = try { remote(id) } catch (error: Problem) {
            if (error.status == 0 && previous != null) return@withLock previous
            if (error.status == 403 || error.status == 404) forget(id, previous)
            throw error
        }
        if (!fresh.editable) {
            forget(id, previous)
            return@withLock fresh
        }
        if (previous != null && (previous.dirty || previous.draft.remote == fresh.draft.remote)) return@withLock previous
        write(previous, fresh)
        fresh
    }

    private suspend fun forget(id: String, previous: SavedMap?) {
        if (previous == null) return
        queue.commit(id, LocalChange(key(id), WireJson.encodeToString(previous), null), false)
    }

    suspend fun stage(before: SavedMap, after: SavedMap) = lock.withLock {
        require(before.editable && !before.conflict && before.sending == null)
        require(after.draft.remote == before.draft.remote && after.sending == null && !after.conflict)
        if (before != after) write(before, after)
    }

    suspend fun discard(before: SavedMap): SavedMap = lock.withLock {
        require(before.sending == null)
        val fresh = remote(before.id)
        if (fresh.editable) write(before, fresh) else forget(before.id, before)
        fresh
    }

    /** Persist the exact packet before I/O. An automatic send must still have
     * the owner's permission at the instant we commit the outgoing command. */
    suspend fun save(before: SavedMap, automatic:Boolean=false): SavedMap = lock.withLock {
        if (before != cached(before.id)) throw Problem(409, "Карта изменена в другом окне. Обновите страницу.")
        val checks=if (automatic) mapOf(autoKey(before.id) to "true") else emptyMap()
        val queued = if (before.sending != null) before else before.copy(sending = before.packet()).also {
            write(before,it,checks)
        }
        onQueued()
        send(queued)
    }

    suspend fun retryPending(except: String? = null) = queue.retry(except) { id ->
        lock.withLock {
            val saved = cached(id)
            if (saved?.sending != null) send(saved)
        }
    }

    private suspend fun send(queued: SavedMap): SavedMap {
        val packet = requireNotNull(queued.sending)
        val result = try {
            http.submit(path(queued.id), packet)
        } catch (error: Problem) {
            when (error.status) {
                409 -> return reconcile(queued)
                400, 413, 422 -> write(queued, queued.copy(sending = null))
                403, 404 -> forget(queued.id, queued)
            }
            throw error
        }
        val fields = applySheetPatches(queued.draft.remote, result.patches)
        val metadata=result.metadata as? JsonObject
        val updated=mapWithPreviewMetadata(fields,metadata,result.version)
        return SavedMap(MapDraft(updated)).also { write(queued, it) }
    }

    private suspend fun comparison(saved:SavedMap):MapReview {
        val fresh=try { remote(saved.id) } catch (problem:Problem) {
            if (problem.status==403 || problem.status==404) forget(saved.id,saved)
            throw problem
        }
        if (!fresh.editable) {
            forget(saved.id,saved)
            throw Problem(403,"Карта больше недоступна для изменения.")
        }
        return MapReview(saved,fresh)
    }

    private suspend fun reconcile(queued: SavedMap): SavedMap {
        val review=comparison(queued)
        val next=if (review.conflicts.isEmpty()) review.resolve(emptyMap())
            else queued.copy(sending=null,conflict=true)
        write(queued,next)
        return next
    }

    suspend fun review(saved:SavedMap):MapReview=lock.withLock {
        require(saved.conflict && saved.sending==null)
        if (cached(saved.id)!=saved) throw Problem(409,"Черновик изменился в другом окне. Откройте карту заново.")
        comparison(saved)
    }

    /** Resolve into a local draft only. A later explicit save uses the reviewed base revision. */
    suspend fun resolve(review:MapReview,choices:Map<MapPart,MapSource>):SavedMap=lock.withLock {
        val previous=review.device
        require(previous.conflict && previous.sending==null)
        if (cached(previous.id)!=previous) throw Problem(409,"Черновик изменился в другом окне. Откройте карту заново.")
        val current=comparison(previous)
        if (current.server.draft.remote!=review.server.draft.remote)
            throw Problem(409,"Карта снова изменилась. Обновите сравнение.")
        val next=current.resolve(choices)
        write(previous,next)
        next
    }
}
