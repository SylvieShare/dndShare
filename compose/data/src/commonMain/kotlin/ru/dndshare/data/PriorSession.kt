package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import ru.dndshare.client.model.WireJson

enum class SessionPreference(val suffix:String) {
    View("primary-view"), History("entity-history"), Locations("location-tree"), Journal("journal")
}

fun interface PriorSessionStorage {
    suspend fun preference(owner:Long,session:String,field:SessionPreference):String?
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

    suspend fun position(view:SessionView):WorldBookmark {
        val saved=read(view,SessionPreference.View)
        val primary=when(saved) {
            "schedule" -> "journal"
            "story","maps","globalMaps","events","settings","music","journal" -> saved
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

    suspend fun meeting(view:SessionView) = read(view,SessionPreference.Journal)?.toLongOrNull()?.takeIf { it>0 }
}
