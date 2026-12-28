package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.referenceId
import ru.dndshare.client.model.*

val worldKinds = listOf(StoryKind.Location,StoryKind.Npc,StoryKind.Quest,StoryKind.Material)
val StoryKind.relationKey get() = endpoint.removeSuffix("s")

@Serializable
data class WorldRef(val kind:StoryKind,val id:Long) {
    init { require(kind in worldKinds && id>0) }

    fun relation(note:String?=null) = buildJsonObject {
        put("type",kind.relationKey)
        put("id",id)
        put("note",note?.trim()?.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
    }

    companion object {
        fun fromBlock(row:JsonObject):WorldRef? {
            val kind=when (row.text("type")) {
                "image","material" -> StoryKind.Material
                "npc" -> StoryKind.Npc
                "location" -> StoryKind.Location
                "quest" -> StoryKind.Quest
                else -> return null
            }
            val key=if (kind==StoryKind.Material) row["materialId"] else (row["data"] as? JsonObject)?.get("referenceId")
            return key.referenceId()?.takeIf { it>0 }?.let { WorldRef(kind,it) }
        }

        fun read(row:JsonObject):WorldRef? {
            val kind=worldKinds.firstOrNull { it.relationKey==row.text("type") } ?: return null
            return row["id"].referenceId()?.takeIf { it>0 }?.let { WorldRef(kind,it) }
        }
    }
}

/** Only a small position is saved. World text, private notes and images
 * always come from the current GM response and never enter this record. */
@Serializable
data class WorldBookmark(
    val section:StoryKind?=null,
    val focus:WorldRef?=null,
    val trail:List<WorldRef> = emptyList(),
    val expanded:Set<Long> = emptySet(),
    val primary:String?=null,
) {
    init {
        require(section==null || section in worldKinds)
        require(focus==null || focus.kind==section)
        require(trail.size<=10 && expanded.size<=4096 && expanded.all { it>0 })
    }

    fun select(kind:StoryKind?,target:WorldRef?=null) = copy(section=kind,focus=target,trail=emptyList(),primary=null)
    fun follow(ref:WorldRef) = if (ref==focus) this else copy(section=ref.kind,focus=ref,primary=null,
        trail=(trail+listOfNotNull(focus)).takeLast(10))

    fun back(known:Set<WorldRef>):WorldBookmark {
        val i=trail.indexOfLast { it in known && it!=focus }
        return if (i<0) copy(trail=emptyList()) else copy(section=trail[i].kind,focus=trail[i],trail=trail.take(i))
    }

    fun openBranch(ids:List<Long>) = copy(expanded=(expanded+ids).toList().takeLast(4096).toSet())
    fun toggle(id:Long) = if (id in expanded) copy(expanded=expanded-id) else openBranch(listOf(id))
}

class WorldPositions internal constructor(private val local:LocalStore,private val prior:PriorSession?=null) {
    private fun key(view:SessionView):String {
        require(view.master)
        return "world-position:"+segment(view.session.uuid)
    }

    suspend fun read(view:SessionView):WorldBookmark {
        val name = key(view)
        return try {
            local.record<WorldBookmark>(name)?.let { return it }
            val inherited=prior?.position(view) ?: return WorldBookmark()
            if (inherited==WorldBookmark()) return inherited
            if (local.replace(name,null,WireJson.encodeToString(inherited))) inherited
            else local.record<WorldBookmark>(name) ?: WorldBookmark()
        }
        catch (e:CancellationException) { throw e }
        catch (_:Exception) { WorldBookmark() }
    }

    suspend fun save(view:SessionView,position:WorldBookmark) = local.cache(key(view),position)
}

data class WorldRow(val ref:WorldRef, val value:JsonObject) {
    val name get()=value.text("name")
    val parent get()=if (ref.kind==StoryKind.Location) value["parentLocationId"].referenceId() else null
    val links get()=value.rows("relations").mapNotNull { row -> WorldRef.read(row)?.let { it to row.text("note") } }
    fun contains(query:String):Boolean {
        if (query.isBlank()) return true
        return searchFields.any { value.text(it).contains(query,true) }
    }
    companion object {
        private val searchFields = listOf("name","role","raceName","bestiaryItemName","description","goal",
            "condition","reward","consequences","notes","caption","content")
    }
}

data class SceneUsage(val id:Long,val scene:JsonObject,val blocks:Int) {
    val context get()=listOf("arcName","chapterNumber","chapterName").map { scene.text(it) }
        .filter(String::isNotBlank).joinToString(" · ")
}

data class WorldLine(val row:WorldRow, val depth:Int=0)
data class LocationMove(val parent:Long?,val before:Long?)
enum class LocationDrop { Before, Inside, After }

/** Immutable catalogue for the four related entity types. Numeric IDs may overlap. */
class WorldCatalogue(world:JsonObject,materials:JsonObject) {
    val rows = worldKinds.flatMap { kind ->
        (if (kind==StoryKind.Material) materials else world).rows(kind.endpoint).mapNotNull { value ->
            val id=value["id"].referenceId()?.takeIf { it>0 } ?: return@mapNotNull null
            WorldRow(WorldRef(kind,id),value)
        }
    }
    val index=rows.associateBy { it.ref }
    val scenes=world.rows("scenes").associateBy { it["id"].referenceId() }
    private val places=rows.filter { it.ref.kind==StoryKind.Location }.associateBy { it.ref.id }
    private val children=places.values.sortedWith(compareBy<WorldRow> { it.value.text("sortOrder").toIntOrNull() ?: 0 }
        .thenBy { it.ref.id }).groupBy { it.parent?.takeIf { parent -> parent!=it.ref.id && parent in places } }

    fun usages(row:WorldRow):List<SceneUsage> = row.value.rows("scenarioUsages")
        .groupBy { it["sceneId"].referenceId() }
        .mapNotNull { (id,links) ->
            if (id==null || id<=0) return@mapNotNull null
            val scene=scenes[id] ?: return@mapNotNull null
            SceneUsage(id,scene,links.sumOf { it.text("blockCount").toIntOrNull()?.coerceAtLeast(1) ?: 1 })
        }.sortedWith(compareBy<SceneUsage> { it.scene.text("arcOrder").toIntOrNull() ?: 0 }
            .thenBy { it.scene.text("chapterNumber").toIntOrNull() ?: Int.MAX_VALUE }
            .thenBy { it.scene.text("chapterNumber").lowercase() }
            .thenBy { it.scene.text("name").lowercase() }
            .thenBy { it.id })

    fun children(id:Long?)=children[id].orEmpty()

    fun ancestors(id:Long):List<WorldRow> {
        val seen=mutableSetOf(id)
        val result=mutableListOf<WorldRow>()
        var node=places[id]
        while (true) {
            val parent=node?.parent ?: break
            if (!seen.add(parent)) break
            node=places[parent] ?: break
            result.add(node)
        }
        return result.asReversed()
    }

    /** Iterative preorder so a deep location tree does not exhaust the mobile stack. */
    fun lines(kind:StoryKind,expanded:Set<Long>,query:String,extra:(WorldRow)->String={ "" }):List<WorldLine> {
        val term=query.trim()
        fun matches(row:WorldRow)=row.contains(term) || extra(row).contains(term,true)
        if (kind!=StoryKind.Location) return rows.filter { it.ref.kind==kind && matches(it) }.map { WorldLine(it) }
        val filter=mutableSetOf<Long>()
        if (term.isNotEmpty()) for (place in places.values) if (matches(place)) {
            var id:Long?=place.ref.id
            while (id!=null && filter.add(id)) id=places[id]?.parent
        }
        val stack=ArrayDeque<WorldLine>()
        val seen=mutableSetOf<Long>()
        val output=mutableListOf<WorldLine>()
        fun add(id:Long?,depth:Int) {
            for (row in children(id).asReversed()) stack.addLast(WorldLine(row,depth))
        }
        add(null,0)
        while (stack.isNotEmpty()) {
            val line=stack.removeLast()
            val id=line.row.ref.id
            if (!seen.add(id) || term.isNotEmpty() && id !in filter) continue
            output.add(line)
            if (term.isNotEmpty() || id in expanded) add(id,line.depth+1)
        }
        return output
    }

    fun placement(id:Long,target:Long?,position:LocationDrop):LocationMove? {
        if (id !in places || id==target) return null
        if (target==null) return LocationMove(null,null)
        val destination=places[target] ?: return null
        if (ancestors(target).any { it.ref.id==id }) return null
        if (position==LocationDrop.Inside) return LocationMove(target,null)
        val siblings=children(destination.parent).filterNot { it.ref.id==id }
        val slot=siblings.indexOfFirst { it.ref.id==target }
        if (slot<0) return null
        val before=if (position==LocationDrop.Before) target else siblings.getOrNull(slot+1)?.ref?.id
        return LocationMove(destination.parent,before)
    }
}

private fun JsonObject.rows(name:String)=(this[name] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
