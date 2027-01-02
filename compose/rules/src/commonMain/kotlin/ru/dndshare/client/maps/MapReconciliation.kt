package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*

private val geometry = listOf("x", "y")
private val identity = listOf("id", "refId", "control", "kind")

/** Map editors send whole rows. Only split known independent fields, keeping coordinates
 * and chapter references atomic. Never infer a new ordering or recreate a missing row. */
fun reconcileMapEdit(edit: SheetEdit, remote: JsonObject): List<SheetPatch>? {
    rebaseSheetEdit(edit,remote)?.let { return it.patches }
    val result = mutableListOf<SheetPatch>()
    for ((i,patch) in edit.patches.withIndex()) {
        val pre = edit.before[i]
        val simple = rebaseSheetEdit(edit.copy(patches=listOf(patch),before=listOf(pre)),remote)
        if (simple != null) {
            result += simple.patches
            continue
        }
        if (patch.op!="set" || patch.path.last() !is JsonObject) return null
        val base = pre.value as? JsonObject ?: return null
        val local = patch.value as? JsonObject ?: return null
        val server = sheetValue(remote,patch.path) as? JsonObject ?: return null
        val fields = patch.path.filterIsInstance<JsonPrimitive>().map { it.content }
        val groups = when (fields) {
            listOf("routes") -> listOf(listOf("name"),listOf("color"),listOf("playerIds"))
            listOf("routes","points") -> listOf(geometry,listOf("name"),listOf("note"),
                listOf("chapterId","additionalChapterIds"),listOf("locationIds"))
            listOf("state","tokens") -> listOf(geometry,listOf("hidden"))
            else -> return null
        }
        for (key in identity) if (base[key]!=server[key]) return null
        val merged = server.toMutableMap()
        val changed = (local.keys + base.keys).filterTo(mutableSetOf()) { local[it] != base[it] }
        for (group in groups) {
            if (!changed.removeAll(group)) continue
            if (group.all { local[it]==server[it] }) continue
            if (group.any { base[it]!=server[it] }) return null
            for (key in group) {
                val value = local[key]
                if (value==null) merged.remove(key) else merged[key]=value
            }
        }
        if (changed.isNotEmpty()) return null
        if (merged!=server) result += patch.copy(value=JsonObject(merged))
    }
    return result
}

/** An explicit review may replace a coordinate pair at an existing stop or bend.
 * Other fields still belong to the reviewed server row. */
fun reviewedAtlasMove(patch: SheetPatch, before: SheetPrecondition?, remote: JsonObject): SheetPatch? {
    if (patch.op!="set" || before==null || before.path!=patch.path || !before.exists ||
        patch.path.size!=4 || patch.path[0]!=JsonPrimitive("routes") ||
        patch.path[2]!=JsonPrimitive("points") || patch.path[1] !is JsonObject ||
        patch.path[3] !is JsonObject) return null
    val original=before.value as? JsonObject ?: return null
    val local=patch.value as? JsonObject ?: return null
    val current=sheetValue(remote,patch.path) as? JsonObject ?: return null
    if (identity.any { original[it]!=current[it] } || original["id"]==null ||
        (original.keys+local.keys).any { it !in geometry && original[it]!=local[it] } ||
        geometry.all { original[it]==local[it] }) return null
    val placement=geometry.associateWith { key ->
        val coordinate=local[key] as? JsonPrimitive ?: return null
        if (coordinate.isString || coordinate.doubleOrNull?.let { it in 0.0..1.0 }!=true) return null
        coordinate
    }
    return patch.copy(value=JsonObject(current+placement))
}
