package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** In-memory history of one open editor. The server revision and mutation
 * id are never taken from an older snapshot, even after an acknowledged save.
 * Locally restored edits remain reversible without an in-memory history. */
class MapHistory private constructor(
    private val last:JsonObject?,
    private val older:List<JsonObject>,
    private val newer:List<JsonObject>,
) {
    constructor():this(null,emptyList(),emptyList())

    private fun previous(draft:MapDraft):List<JsonObject> {
        if (last==draft.document) return older
        val recent=draft.edits.takeLast(32)
        var value=applySheetPatches(draft.remote,draft.edits.dropLast(recent.size))
        return recent.map { patch ->
            val snapshot=value.getValue("document").jsonObject
            value=applySheetPatches(value,listOf(patch))
            snapshot
        }
    }

    fun canUndo(draft:MapDraft)=if (last==draft.document) older.isNotEmpty() else draft.edits.isNotEmpty()
    fun canRedo(draft:MapDraft)=last==draft.document && newer.isNotEmpty()

    fun record(before:MapDraft,after:MapDraft):MapHistory {
        if (before.document==after.document) return this
        val past=previous(before)
        return MapHistory(after.document,(past+before.document).takeLast(32),emptyList())
    }

    private fun restore(draft:MapDraft,target:JsonObject):MapDraft {
        val clean=draft.copy(edits=emptyList(),mutation=Uuid.random().toString())
        if (clean.document==target) return clean
        if (draft.edits.isNotEmpty()) {
            val popped=draft.undo()
            if (popped.document==target) return popped
        }
        // A pre-save state is a new revision guarded by the current base.
        return clean.change(SheetPatch(path=sheetPath("document"),value=target))
    }

    fun undo(draft:MapDraft):Pair<MapDraft,MapHistory> {
        require(canUndo(draft))
        val same=last==draft.document
        val remaining=previous(draft)
        val target=remaining.last()
        val future=if (same) newer else emptyList()
        return restore(draft,target) to MapHistory(target,remaining.dropLast(1),(future+draft.document).takeLast(32))
    }

    fun redo(draft:MapDraft):Pair<MapDraft,MapHistory> {
        require(canRedo(draft))
        val target=newer.last()
        return restore(draft,target) to MapHistory(target,(older+draft.document).takeLast(32),newer.dropLast(1))
    }
}
