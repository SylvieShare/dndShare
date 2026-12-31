package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import ru.dndshare.client.model.WireJson

enum class SessionPreference(val suffix:String) {
    View("primary-view"), History("entity-history"), Locations("location-tree"), Journal("journal"), Arc("last-arc"), Workspace("workspace"), Timers("timer-windows")
}

fun interface PriorSessionStorage {
    suspend fun preference(owner:Long,session:String,field:SessionPreference):String?
    suspend fun camera(owner:Long,session:String,kind:StoryKind,parent:Long):String? = null
}

/** All saved identifiers are hints. The live session decides access and resolves the records. */
internal class PriorSession(private val storage:PriorSessionStorage,private val owner:Long) {
    private suspend fun read(view:SessionView,field:SessionPreference):String? {
        require(view.master && owner>0)
        return try { storage.preference(owner,segment(view.session.uuid),field)?.takeIf { it.length<=131072 } }
        catch (e:CancellationException) { throw e }
        catch (_:Exception) { null }
    }

    private suspend fun array(view:SessionView,field:SessionPreference):List<JsonElement> {
        val raw=read(view,field) ?: return emptyList()
        return try { (WireJson.parseToJsonElement(raw) as? JsonArray).orEmpty() }
        catch (_:IllegalArgumentException) { emptyList() }
    }

    private fun obj(raw:String?):JsonObject? {
        if (raw==null || raw.length>4096) return null
        return try { WireJson.parseToJsonElement(raw) as? JsonObject }
        catch (_:IllegalArgumentException) { null }
    }

    private suspend fun workspace(view:SessionView) = obj(read(view,SessionPreference.Workspace))

    suspend fun openStory(view: SessionView, story: Story): StoryOpening {
        val arc = read(view, SessionPreference.Arc)?.toLongOrNull()?.takeIf { it > 0 }
        val state = workspace(view) ?: return StoryOpening(arc)
        val mode = (state["mode"] as? JsonPrimitive)?.content
        if (mode != "scenes" && mode != "combat") return StoryOpening(arc)
        val level = (state["level"] as? JsonPrimitive)?.content
        fun positive(key: String) = (state[key] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
        val chapter = positive("chapterId")
        val scene = if (level == "blocks" && chapter != null) positive("sceneId") else null
        val fallback = if (mode == "combat")
            (view.currentChapter?.get("id") as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
        else null
        val opening = StoryPosition(arc, chapter, scene).open(story, fallback)
        // Vue also saves a chapter as combat context when launched at the arc
        // overview. Only the nested levels navigate into that chapter on return.
        return if (mode == "combat" && level != "scenes" && level != "blocks")
            StoryOpening(opening.arc) else opening
    }

    suspend fun camera(room:String,kind:StoryKind,parent:Long):PriorCamera? {
        val value=try { obj(storage.camera(owner,room,kind,parent)) }
        catch (e:CancellationException) { throw e }
        catch (_:Exception) { null } ?: return null
        fun number(key:String)=(value[key] as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() }
        val scale=number("zoom")?.takeIf { it>0 }?.coerceIn(.15f,3.2f) ?: return null
        return PriorCamera(scale,BoardPoint(number("x") ?: return null,number("y") ?: return null))
    }

    suspend fun position(view:SessionView):WorldBookmark {
        val selected=read(view,SessionPreference.View)
        val saved=if ((selected==null || selected=="story") &&
            (workspace(view)?.get("mode") as? JsonPrimitive)?.content=="combat") "combat" else selected
        val primary=when(saved) {
            "schedule" -> "journal"
            "combat","story","maps","globalMaps","events","settings","music","journal" -> saved
            else -> null
        }
        val section=worldKinds.find { it.endpoint==saved }
        val expanded=array(view,SessionPreference.Locations).mapNotNull {
            (it as? JsonPrimitive)?.longOrNull?.takeIf { id -> id>0 }
        }.takeLast(4096).toSet()
        val history=array(view,SessionPreference.History).mapNotNull {
            val row=it as? JsonObject ?: return@mapNotNull null
            val type=(row["type"] as? JsonPrimitive)?.content
            val kind=worldKinds.find { it.relationKey==type } ?: return@mapNotNull null
            val id=(row["id"] as? JsonPrimitive)?.longOrNull?.takeIf { id -> id>0 } ?: return@mapNotNull null
            WorldRef(kind,id)
        }.takeLast(10)
        return WorldBookmark(section=section,expanded=expanded,trail=history,primary=primary)
    }

    suspend fun timers(view:SessionView):Map<String,BoardPoint> {
        val data=read(view,SessionPreference.Timers) ?: return emptyMap()
        val rows=try { WireJson.parseToJsonElement(data) as? JsonObject }
        catch (_:IllegalArgumentException) { null } ?: return emptyMap()
        return buildMap {
            for ((id,value) in rows) {
                val point=value as? JsonObject ?: continue
                if ((id.toLongOrNull() ?: 0)<=0) continue
                fun coordinate(key:String)=(point[key] as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() }
                put(id,BoardPoint(coordinate("x") ?: continue,coordinate("y") ?: continue))
            }
        }
    }

    suspend fun meeting(view:SessionView) = read(view,SessionPreference.Journal)?.toLongOrNull()?.takeIf { it>0 }
}
