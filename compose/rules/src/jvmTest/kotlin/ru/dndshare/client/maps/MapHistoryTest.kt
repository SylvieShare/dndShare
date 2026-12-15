package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.test.*

class MapHistoryTest {
    private val first=MapDraft(buildJsonObject {
        put("id","room")
        put("revision",4)
        put("owned",true)
        put("name","Зал")
        put("document",newMapDocument(6,4))
    })
    private fun saved(draft:MapDraft,next:Int)=MapDraft(JsonObject(draft.current+mapOf(
        "revision" to JsonPrimitive(next),"name" to JsonPrimitive("Север"))))

    @Test fun undoAndRedoAcrossAcknowledgementsPreserveCurrentRevision() {
        val a=first.grid(false)
        val b=a.tags(listOf("Архив"))
        val history=MapHistory().record(first,a).record(a,b)
        val ack=saved(b,5)
        val (back,one)=history.undo(ack)
        assertEquals(a.document,back.document)
        assertEquals(5L,back.packet.baseVersion)
        assertEquals(JsonPrimitive("Север"),back.current["name"])
        assertNotEquals(ack.mutation,back.mutation)
        val after=saved(back,6)
        val (origin,two)=one.undo(after)
        assertEquals(first.document,origin.document)
        assertFalse(two.canUndo(origin))
        assertTrue(two.canRedo(origin))
        val (again,three)=two.redo(origin)
        assertEquals(a.document,again.document)
        assertTrue(again.edits.isEmpty())
        val (last,_)=three.redo(again)
        assertEquals(b.document,last.document)
        assertEquals(6L,last.packet.baseVersion)
    }

    @Test fun rejectUnrelatedHistoryAndClearForwardBranch() {
        val next=first.lighting(true)
        val history=MapHistory().record(first,next)
        val (back,reverted)=history.undo(next)
        assertTrue(reverted.canRedo(back))
        assertTrue(back.edits.isEmpty())
        val other=back.tags(listOf("Новый"))
        assertFalse(reverted.record(back,other).canRedo(other))
        assertFalse(history.canUndo(saved(other,5)))
        assertFalse(reverted.canRedo(saved(other,5)))
        assertFailsWith<IllegalArgumentException> { history.undo(saved(other,5)) }
    }

    @Test fun locallyRestoredUnsavedStepsKeepEarlierWork() {
        val a=first.grid(false)
        val b=a.lighting(true)
        val (firstUndo,h)=MapHistory().undo(b)
        assertEquals(a.document,firstUndo.document)
        assertEquals(a.edits,firstUndo.edits)
        val (again,restored)=h.redo(firstUndo)
        assertEquals(b.document,again.document)
        val (undoRestored,after)=restored.undo(again)
        assertEquals(a.document,undoRestored.document)
        assertTrue(after.canUndo(undoRestored))
        assertEquals(first.document,after.undo(undoRestored).first.document)
    }
}
