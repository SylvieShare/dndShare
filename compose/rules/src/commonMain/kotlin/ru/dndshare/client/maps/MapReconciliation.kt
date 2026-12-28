package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*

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
            listOf("routes","points") -> listOf(listOf("x","y"),listOf("name"),listOf("note"),
                listOf("chapterId","additionalChapterIds"),listOf("locationIds"))
            listOf("state","tokens") -> listOf(listOf("x","y"),listOf("hidden"))
            else -> return null
        }
        for (key in listOf("id","refId","control","kind")) if (base[key]!=server[key]) return null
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
