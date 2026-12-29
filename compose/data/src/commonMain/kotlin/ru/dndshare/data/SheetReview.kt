package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*

// Only a single, identified destination can be detached after an explicit server refusal.
internal fun SheetEdit.chronicleSession(): String? {
    val record = metadata.singleOrNull() ?: return null
    if (record.keys != setOf("events")) return null
    val events = record["events"] as? JsonArray ?: return null
    return events.map { raw ->
        val id = (raw as? JsonObject)?.get("sessionUuid") as? JsonPrimitive ?: return null
        if (!id.isString || id.content.isBlank()) return null
        id.content
    }.distinct().singleOrNull()
}

private fun SheetEdit.canDetach(): Boolean {
    if (patches.isEmpty() || chronicleSession() == null) return false
    return metadata.single().getValue("events").jsonArray.all {
        it.jsonObject["type"] in setOf(JsonPrimitive("resource_used"), JsonPrimitive("rest_completed"),
            JsonPrimitive("spell_slot_changed"), JsonPrimitive("hp_changed"))
    }
}

data class FieldDifference(val path: List<JsonElement>, val local: JsonElement?, val server: JsonElement?)

/** The old choices are intentionally discarded when a newer server snapshot arrives. */
class SheetReviewChanged internal constructor(val updated: SheetReview) :
    Problem(409, "Лист изменился во время сравнения. Проверьте новые значения.")

class SheetReview internal constructor(
    internal val previous: SavedSheet,
    internal val remote: CharacterSheet,
    internal val kept: List<SheetEdit>,
    internal val cursor: JsonObject,
    internal val index: Int,
    val differences: List<FieldDifference>,
    val canKeep: Boolean,
) {
    val rejected get() = index == 0 && previous.rejected
    val lostSession get() = rejected && previous.lostSession
    val finished get() = index == previous.draft.edits.size
    val retainedCount get() = kept.size
    val skippedCount get() = index - kept.size

    /** A multi-field command is indivisible. Never blindly replay inventory operations or roll metadata. */
    fun choose(keepLocal: Boolean): SheetReview {
        require(!finished && (!keepLocal || canKeep))
        val kept = kept.toMutableList()
        var doc = cursor
        if (keepLocal) {
            val edit = createSheetEdit(cursor, previous.draft.edits[index].patches)
            doc = applySheetPatches(doc, edit.patches)
            kept.add(edit)
        }
        return advance(previous, remote, kept, doc, index + 1)
    }

    internal companion object {
        fun start(previous: SavedSheet, remote: CharacterSheet) =
            advance(previous, remote, mutableListOf(), remote.data, 0)

        private fun advance(
            previous: SavedSheet, remote: CharacterSheet, kept: MutableList<SheetEdit>,
            document: JsonObject, start: Int,
        ): SheetReview {
            var doc = document
            val edits = previous.draft.edits
            for (i in start until edits.size) {
                val edit = edits[i]
                val safe = if (i == 0 && previous.rejected) null else runCatching {
                    val moved = requireNotNull(rebaseSheetEdit(edit, doc))
                    doc = applySheetPatches(doc, moved.patches)
                    moved
                }.getOrNull()
                if (safe != null) {
                    if (safe.patches.isNotEmpty() || safe.metadata.isNotEmpty()) kept += safe
                    continue
                }
                val local = runCatching { applySheetPatches(doc, edit.patches) }.getOrNull()
                val plain = edit.metadata.isEmpty() && local != null && edit.patches.all {
                    it.op == "set" && it.value is JsonPrimitive &&
                        sheetValue(doc, it.path).let { old -> old == null || old is JsonPrimitive }
                }
                val fields = edit.patches.flatMap { patch ->
                    val desired = patch.value.takeUnless { patch.op == "remove" }
                    val actual = sheetValue(doc, patch.path)
                    fieldDifferences(desired, actual, patch.path).ifEmpty {
                        listOf(FieldDifference(patch.path, desired, actual))
                    }
                }
                // Saving outside the session is an explicit new edit. Never copy a stale
                // resource total over a different version or resend its old event.
                val detachable = i == 0 && previous.lostSession && previous.rejected &&
                    remote.version == previous.sheet.version && remote.data == previous.sheet.data &&
                    local != null && edit.canDetach() && rebaseSheetEdit(edit, doc) != null
                return SheetReview(previous, remote, kept, doc, i, fields, plain || detachable)
            }
            return SheetReview(previous, remote, kept, doc, edits.size, emptyList(), false)
        }
    }
}
