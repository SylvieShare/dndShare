package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*

data class FieldDifference(val path: List<JsonElement>, val local: JsonElement?, val server: JsonElement?)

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
                val fields = edit.patches.map { patch ->
                    FieldDifference(patch.path, patch.value.takeUnless { patch.op == "remove" }, sheetValue(doc, patch.path))
                }
                return SheetReview(previous, remote, kept, doc, i, fields, plain)
            }
            return SheetReview(previous, remote, kept, doc, edits.size, emptyList(), false)
        }
    }
}
