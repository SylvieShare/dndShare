package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Both the history screen and recovery use the same descending, exclusive id cursor. */
internal suspend fun Transport.sheetHistoryPage(id:String,before:Long?):List<JsonObject> {
    require(before==null || before>0)
    val result=json("/char/"+segment(id)+"/history"+(before?.let { "?before=$it" } ?: ""))
    val rows=result["changes"] as? JsonArray ?: throw Problem(502,"Не удалось получить историю.")
    var cursor=before
    return rows.map { raw ->
        val change=raw.objectValue()
        val key=change["id"].referenceId()
        if (key==null || key<=0 || cursor?.let { key>=it }==true)
            throw Problem(502,"Неверный порядок записей истории.")
        cursor=key
        change
    }
}

/** Confirmation is read-only. Match the exact transaction, including journal metadata.
 * The server records a canonical diff, so compare its result against the reviewed base. */
internal suspend fun Transport.recordedSheetEdit(
    target:PriorTarget,owner:Long,queue:PriorQueue,expected:JsonObject,
):Boolean {
    val packet=queue.flight?.packet ?: return false
    var before:Long?=null
    while (true) {
        val page=sheetHistoryPage(target.id,before)
        for (row in page) {
            val from=row.text("fromVersion").toLongOrNull() ?: return false
            if (from<packet.baseVersion) return false
            if (from!=packet.baseVersion) continue
            if (row.text("mutationId")!=packet.mutationId || row["authorUserId"].referenceId()!=owner ||
                row.text("version").toLongOrNull()!=from+1 || row["metadata"]!=JsonArray(packet.metadata)) return false
            val patches=row["patches"] as? JsonArray ?: return false
            return try {
                val operations=WireJson.decodeFromJsonElement<List<SheetPatch>>(patches)
                applySheetPatches(queue.base,operations)==expected
            } catch (_:IllegalArgumentException) { false } catch (_:IllegalStateException) { false }
        }
        if (page.size<50) return false
        before=page.last().getValue("id").referenceId() ?: return false
    }
}

/** A later server change cannot be allowed to alter the meaning of an unsent action.
 * Only independent, unchanged top-level fields may follow a confirmed receipt. */
internal fun independentTail(rest:List<PriorGroup>,expected:JsonObject,remote:JsonObject):Boolean =
    rest.all { group ->
        group.metadata["events"].arrayValue().isEmpty() && group.patches.all { patch ->
            val field=patch.path.take(if (patch.path.firstOrNull()==JsonPrimitive("values")) 2 else 1)
            field.isNotEmpty() && sheetValue(expected,field)==sheetValue(remote,field)
        }
    }
