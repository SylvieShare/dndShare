package ru.dndshare.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.sceneBlockWidths
import ru.dndshare.client.session.blockWidthRange
import ru.dndshare.client.character.*

@kotlinx.serialization.Serializable
enum class StoryKind(val endpoint: String, val level: String = "") {
    Arc("arcs"), Chapter("chapters","chapters"), Scene("scenes","scenes"), Block("items","blocks"),
    Location("locations"), Npc("npcs"), Quest("quests"), Material("materials"),
}

internal fun StoryKind.edgeFields() = when (this) {
    StoryKind.Chapter -> listOf("chapter-edges", "arcId", "fromChapterId", "toChapterId")
    StoryKind.Scene -> listOf("scene-edges", "chapterId", "fromSceneId", "toSceneId")
    StoryKind.Block -> listOf("block-edges", "sceneId", "fromItemId", "toItemId")
    else -> error("Invalid graph type")
}

private val storyFields = mapOf(
    StoryKind.Arc to setOf("name", "description"),
    StoryKind.Chapter to setOf("arcId", "name", "description", "number", "status", "imageId",
        "imageFocalX", "imageFocalY", "positionX", "positionY"),
    StoryKind.Scene to setOf("name", "status", "imageId", "locationId"),
    StoryKind.Block to setOf("data", "title", "materialId", "width"),
    StoryKind.Location to setOf("name", "kind", "description", "parentLocationId", "imageId", "relations"),
    StoryKind.Npc to setOf("name", "description", "role", "color", "raceItemId", "bestiaryItemId",
        "imageId", "imageFocalX", "imageFocalY", "relations"),
    StoryKind.Quest to setOf("name", "status", "goal", "condition", "reward", "consequences", "notes", "relations"),
    StoryKind.Material to setOf("name", "kind", "caption", "content", "noteStyle", "assetId", "relations"),
)

private val portraitKeys = setOf("imageId","imageFocalX","imageFocalY")

/** A focal point belongs to one photo. Never merge its coordinates into
 * a different image selected by a concurrent editor. */
private fun JsonObject.portrait() = filterKeys { it in portraitKeys }

fun worldImageChange(kind: StoryKind, id: Long?): JsonObject {
    require(kind == StoryKind.Location || kind == StoryKind.Npc)
    require(id == null || id > 0)
    return buildJsonObject {
        put("imageId",id?.let(::JsonPrimitive) ?: JsonNull)
        if (kind == StoryKind.Npc) {
            put("imageFocalX",.5)
            put("imageFocalY",.5)
        }
    }
}

internal fun storyPayload(kind: StoryKind, previous: JsonObject?, fields: JsonObject): JsonObject {
    val source = previous.orEmpty() + fields
    val editing = previous != null
    return buildJsonObject {
        for (key in storyFields.getValue(kind)) {
            val value=source[key] ?: continue
            // The scene endpoint is a partial update. A title edit must never
            // restore a different editor's older width, body or attachment.
            if (kind==StoryKind.Block && editing && value==previous[key]) continue
            put(key,value)
        }
        if ("relations" in storyFields.getValue(kind)) {
            val rows = source["relations"].arrayValue().filterIsInstance<JsonObject>()
            put("relations", JsonArray(rows.map { row -> JsonObject(row.filterKeys { it in setOf("type","id","note") }) }))
        }
        if (kind == StoryKind.Block) {
            if (editing) {
                put("dataChanged", source["data"] != previous.get("data"))
                put("materialChanged", source["materialId"] != previous.get("materialId"))
            } else {
                put("type", source["type"] ?: JsonPrimitive("text"))
                val type = (source["type"] as? JsonPrimitive)?.content ?: "text"
                require(type in sceneBlockWidths)
                put("width", source["width"] ?: JsonPrimitive(sceneBlockWidths.getValue(type)))
            }
        }
        if (!editing && kind in setOf(StoryKind.Block, StoryKind.Scene)) {
            put("x", source["positionX"] ?: JsonPrimitive(0))
            put("y", source["positionY"] ?: JsonPrimitive(0))
        }
    }
}

/** Only instantiate for an owner view. Private graph content is never put in the public player projection. */
class Story internal constructor(private val http: Transport, view: SessionView, private val drafts:FormDrafts?=null) {
    init { require(view.master) }
    val session = view.session
    private val base = "/sessions/" + segment(view.session.uuid)
    private fun valid(id: Long?) = requireNotNull(id).also { require(it > 0) }
    suspend fun reorderArcs(ids:List<Long>) {
        require(ids.size>1 && ids.all { it>0 } && ids.distinct().size==ids.size)
        http.call("$base/arcs-order","PATCH",buildJsonObject { put("ids",JsonArray(ids.map(::JsonPrimitive))) })
    }
    suspend fun chapters() = http.json("$base/chapter-graph")
    suspend fun scenes(chapter: Long) = http.json("$base/chapters/${valid(chapter)}/scene-graph")
    suspend fun blocks(scene: Long) = http.json("$base/scenes/${valid(scene)}/block-graph")
    private suspend fun worldData(path:String) = try {
        http.json("$base/$path")
    } catch (error:Problem) {
        if (error.status==403) drafts?.forgetWorld(session.uuid)
        throw error
    }
    suspend fun world() = worldData("world")
    suspend fun materials() = worldData("materials")
    suspend fun images(npc: Boolean) = http.json("/session-images?scope=" + if (npc) "npc" else "story")
        .getValue("images").arrayValue().map { it.jsonObject }

    private fun endpoint(kind: StoryKind, parent: Long?, id: Long?): String {
        val path = when {
            kind == StoryKind.Block -> "scenes/${valid(parent)}/items"
            kind == StoryKind.Scene && id == null -> "chapters/${valid(parent)}/scenes"
            else -> kind.endpoint
        }
        return "$base/$path" + if (id == null) "" else "/${valid(id)}"
    }

    // Independent owner-only projections. Publish a catalogue only after both
    // have passed their access checks, including during a role change.
    suspend fun catalogue() = coroutineScope {
        val records = async { world() }
        val assets = materials()
        WorldCatalogue(records.await(), assets)
    }

    private suspend fun current(kind:StoryKind,id:Long):JsonObject {
        require(kind in worldKinds)
        val data=if (kind==StoryKind.Material) materials() else world()
        return data[kind.endpoint].arrayValue().filterIsInstance<JsonObject>()
            .firstOrNull { it["id"].referenceId()==id } ?: throw Problem(404,"Запись удалена или недоступна.")
    }

    /** The world API replaces a complete entity. Merge only the fields edited
     * here into a fresh snapshot, and reject concurrent edits to those fields.
     * Submit the version of that fresh snapshot, including its relations. */
    suspend fun save(kind: StoryKind, parent: Long?, previous: JsonObject?, fields: JsonObject): Long? {
        val id = previous?.let { valid(it.text("id").toLongOrNull()) }
        var version:String?=null
        val body = if (previous!=null && id!=null && kind in worldKinds) {
            val fresh = current(kind,id)
            version=fresh.text("editVersion")
            val before = storyPayload(kind,previous,previous)
            val next = storyPayload(kind,previous,fields)
            val remote = storyPayload(kind,fresh,fresh)
            val changes = next.filter { (name,value) -> name!="relations" && value!=before[name] && value!=remote[name] }.toMutableMap()
            if (next["relations"]!=before["relations"]) {
                val links=mergeWorldLinks(before,next,remote)
                if (links!=remote["relations"]) changes["relations"]=links
            }
            if (kind==StoryKind.Npc && changes.keys.any { it in portraitKeys } &&
                before.portrait()!=remote.portrait()) throw EditConflict(next,remote)
            if (changes.isEmpty()) return id
            if (changes.keys.any { it!="relations" && remote[it]!=before[it] })
                throw EditConflict(next,remote)
            // Changing material kind also determines which content and asset survive.
            if (kind==StoryKind.Material) {
                val group=setOf("kind","content","noteStyle","assetId","caption")
                if (changes.keys.any { it in group } && group.any { before[it]!=remote[it] && remote[it]!=next[it] })
                    throw EditConflict(next,remote)
            }
            val merged=JsonObject(remote+changes)
            if (kind==StoryKind.Material) materialBody(merged,fresh) else merged
        } else {
            val payload=storyPayload(kind,previous,fields)
            if (kind==StoryKind.Material) materialBody(payload,previous) else payload
        }
        val path=endpoint(kind,parent,id)
        if (version!=null && id!=null) {
            val guarded=path.guardedBy(version)
            compareOnConflict(body,{
                val latest=current(kind,id)
                storyPayload(kind,latest,latest)
            }) { http.call(guarded,"PATCH",body) }
            return id
        }
        val result=http.call(path,if (id==null) "POST" else "PATCH",body)
        if (id!=null || kind !in worldKinds) return id
        return runCatching { WireJson.parseToJsonElement(result).jsonObject["id"].referenceId() }.getOrNull()
    }

    suspend fun resizeBlock(scene:Long,id:Long,width:Int): JsonObject {
        require(width in blockWidthRange)
        val saved=http.json(endpoint(StoryKind.Block,scene,id),"PATCH",buildJsonObject { put("width",width) })
        if (saved["id"].referenceId()!=id || saved["sceneId"].referenceId()!=scene ||
            saved["width"].number()!=width) throw Problem(502,"Не удалось проверить сохранённую ширину блока.")
        return saved
    }

    suspend fun deleteRecord(kind:StoryKind,previous:JsonObject) {
        require(kind in worldKinds)
        val id=valid(previous["id"].referenceId())
        val latest=current(kind,id)
        val draft=storyPayload(kind,previous,previous)
        val remote=storyPayload(kind,latest,latest)
        if (draft!=remote) throw EditConflict(draft,remote)
        val path=endpoint(kind,null,id).guardedBy(latest.text("editVersion"))
        compareOnConflict(draft,{
            val current=current(kind,id)
            storyPayload(kind,current,current)
        }) { http.call(path,"DELETE") }
    }

    suspend fun moveLocation(id: Long,move: LocationMove) {
        require(move.parent!=id && move.before!=id)
        http.call("$base/locations/${valid(id)}/move","PATCH",buildJsonObject {
            put("parentLocationId",move.parent?.let { JsonPrimitive(valid(it)) } ?: JsonNull)
            put("beforeLocationId",move.before?.let { JsonPrimitive(valid(it)) } ?: JsonNull)
        })
    }

    suspend fun remove(kind: StoryKind, parent: Long?, id: Long) {
        http.call(endpoint(kind, parent, valid(id)), "DELETE")
    }
    suspend fun edge(kind: StoryKind, parent: Long, from: Long, to: Long, label: String, both: Boolean, id: Long? = null) {
        require(from != to)
        val (path, group, start, end) = kind.edgeFields()
        val target = "$base/$path" + if (id == null) "" else "/${valid(id)}"
        http.call(target, if (id == null) "POST" else "PATCH", buildJsonObject {
            put(group, valid(parent)); put(start, valid(from)); put(end, valid(to))
            put("label", label.trim().take(500)); put("bidirectional", both)
        })
    }
    suspend fun unlink(kind: StoryKind, id: Long) {
        http.call("$base/${kind.edgeFields().first()}/${valid(id)}", "DELETE")
    }
    private fun selection(kind: StoryKind, ids: Set<Long>, status: String? = null): JsonObject {
        require(kind.level.isNotEmpty() && ids.size in 1..200 && ids.all { it > 0 })
        if (status != null) {
            require(kind == StoryKind.Chapter || kind == StoryKind.Scene)
            require(status in setOf("none","draft","planned","ready","available","in_progress","paused",
                "completed","failed","skipped","cancelled"))
        }
        return buildJsonObject {
            put("level",kind.level)
            put("ids",JsonArray(ids.sorted().map(::JsonPrimitive)))
            if (status != null) put("status",status)
        }
    }

    suspend fun updateStatus(kind: StoryKind, ids: Set<Long>, status: String) {
        http.call("$base/graph-nodes/status","PATCH",selection(kind,ids,status))
    }

    suspend fun removeNodes(kind: StoryKind, ids: Set<Long>) {
        http.call("$base/graph-nodes/delete","POST",selection(kind,ids))
    }

    internal suspend fun move(kind: StoryKind, parent: Long, command: BoardMove, snapshot: JsonObject) {
        require(kind.level.isNotEmpty() && parent>0)
        val rows=snapshot[kind.endpoint].arrayValue().filterIsInstance<JsonObject>().associateBy { it["id"].referenceId() }
        http.call("$base/graph-nodes/positions", "PATCH", buildJsonObject {
            put("level",kind.level)
            put("positions",buildJsonArray {
                for (move in command.changes) {
                    val original=rows.getValue(move.id)
                    add(buildJsonObject {
                        put("id",valid(move.id));put("x",move.to.x);put("y",move.to.y)
                        // Preserve the server's original double precision, independently of display rounding.
                        put("expected",buildJsonObject {
                            put("parentId",parent)
                            put("x",original["positionX"] ?: JsonPrimitive(0))
                            put("y",original["positionY"] ?: JsonPrimitive(0))
                        })
                    })
                }
            })
        })
    }
}

internal fun materialBody(payload:JsonObject,previous:JsonObject?=null):JsonObject {
    val kind=payload.text("kind")
    val fields=payload.toMutableMap()
    when (kind) {
        "text","note" -> {
            if (payload.text("content").isBlank()) throw Problem(400,"Заполните текст материала.")
            fields["assetId"]=JsonNull
            if (previous?.text("kind") !in setOf("note","text")) fields["caption"]=JsonNull
            if (kind=="text") fields["noteStyle"]=JsonNull
            else if (payload.text("noteStyle") !in setOf("parchment","letter","arcane","dossier"))
                throw Problem(400,"Выберите стиль записки.")
        }
        "image","map","video" -> {
            if ((payload["assetId"].referenceId() ?: 0L)<=0L)
                throw Problem(400,if (kind=="video") "Выберите видео." else "Выберите изображение.")
            fields["content"]=JsonNull
            fields["noteStyle"]=JsonNull
        }
        else -> throw Problem(400,"Выберите тип материала.")
    }
    return JsonObject(fields)
}
