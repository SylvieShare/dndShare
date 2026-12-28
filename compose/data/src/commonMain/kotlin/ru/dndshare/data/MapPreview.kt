package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

private val signatureFormat=Regex("[0-9a-f]{64}")
private val previewFields=setOf("previewSignature","previewModelsSignature","previewStale","previewUrl")

data class PreviewTarget internal constructor(val id:String,val revision:Long,val signature:String)

private fun target(id:String,revision:Long,signature:String,stored:String?,stale:Boolean):PreviewTarget? {
    if (revision<=0 || !signatureFormat.matches(signature) || (!stored.isNullOrBlank() && !stale)) return null
    return PreviewTarget(id,revision,signature)
}

fun MapSummary.previewTarget():PreviewTarget? =
    if (!owned || tileCount+objectCount<=0) null else target(id,revision,previewSignature,previewUrl,previewStale)

fun SavedMap.previewTarget():PreviewTarget? {
    if (!editable || dirty || conflict || sending!=null) return null
    val map=draft.remote
    return target(id,map.text("revision").toLongOrNull() ?: return null,map.text("previewSignature"),
        map.text("previewUrl"),map["previewStale"]==JsonPrimitive(true))
}

// Never associate the previous thumbnail signature with a newly acknowledged document.
internal fun mapWithPreviewMetadata(fields:JsonObject,meta:JsonObject?,revision:Long):JsonObject {
    val verified=meta?.takeIf { it.text("id")==fields.text("id") && it.text("revision").toLongOrNull()==revision }
    return JsonObject((fields-previewFields)+verified.orEmpty().filterKeys { it in previewFields || it=="changedAt" }+
        ("revision" to JsonPrimitive(revision)))
}
