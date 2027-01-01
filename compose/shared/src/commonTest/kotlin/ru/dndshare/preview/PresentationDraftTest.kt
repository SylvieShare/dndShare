package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.sessions.PresentationDraft

class PresentationDraftTest {
    private val showing = buildJsonObject {
        put("revision",7);put("mode","material");put("materialId",41)
        put("visible",true);put("effect","none");put("displayScale",100)
    }

    @Test fun blackoutAndResumeKeepTheUnappliedAppearance() {
        val draft = PresentationDraft().set(showing,"effect",JsonPrimitive("fog"))
        val hidden = JsonObject(showing+mapOf("visible" to JsonPrimitive(false),"revision" to JsonPrimitive(8)))
        assertFalse(draft.conflicts(hidden))
        assertEquals(JsonPrimitive("fog"),draft.form(hidden)["effect"])
        assertEquals(JsonPrimitive(false),draft.form(hidden)["visible"])
        assertEquals(JsonPrimitive(8),draft.form(hidden)["revision"])
        val resumed = JsonObject(showing+("revision" to JsonPrimitive(9)))
        assertEquals(JsonPrimitive("fog"),draft.form(resumed)["effect"])
        assertEquals(JsonPrimitive(true),draft.form(resumed)["visible"])
    }

    @Test fun anotherMastersEditsNeedReviewOnlyForFieldsInTheDraft() {
        val draft = PresentationDraft().set(showing,"effect",JsonPrimitive("fog"))
        val theirScale = JsonObject(showing+("displayScale" to JsonPrimitive(125)))
        assertFalse(draft.conflicts(theirScale))
        assertEquals(JsonPrimitive(125),draft.form(theirScale)["displayScale"])
        val theirEffect = JsonObject(theirScale+("effect" to JsonPrimitive("rain")))
        assertTrue(draft.conflicts(theirEffect))
        val kept = draft.rebase(theirEffect)
        assertFalse(kept.conflicts(theirEffect))
        assertEquals(JsonPrimitive("fog"),kept.form(theirEffect)["effect"])
        assertFalse(kept.changed(JsonObject(theirEffect+("effect" to JsonPrimitive("fog")))))
    }

    @Test fun reviewedMaterialSelectionRestoresItsModeAfterAnotherMasterClearsTheScreen() {
        val draft = PresentationDraft().chooseOutput(showing,"material",JsonPrimitive(42))
        val cleared = JsonObject(showing+mapOf("mode" to JsonPrimitive("idle"),"materialId" to JsonNull))
        assertTrue(draft.conflicts(cleared))
        val kept = draft.rebase(cleared)
        assertFalse(kept.conflicts(cleared))
        assertEquals(JsonPrimitive("material"),kept.form(cleared)["mode"])
        assertEquals(JsonPrimitive(42),kept.form(cleared)["materialId"])
    }
}
