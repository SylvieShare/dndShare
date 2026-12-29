package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.creation.*

class FeatChoiceDraftTest {
    private val choice=CreationChoice("feats","Черты",1,listOf("55" to "Атлет"),itemOptions=true)
    private val before=CreationDraft(name="Мира",choices=mapOf(
        "feats" to listOf("55"), "55|ability" to listOf("2"), "origin:55|ability" to listOf("4"),
        "spells1" to listOf("123")))
    private fun context(draft:CreationDraft)=CreationContext(draft,emptyList(),HandbookMetadata(),JsonObject(emptyMap()))

    @Test fun applyingAnOpenFeatCannotRestoreStaleSpellsOrAnotherCopy() {
        val change=choice.editFeat("55",before)
        val latest=before.copy(name="Новое имя",choices=mapOf(
            "feats" to listOf("55"), "55|ability" to listOf("1"), "origin:55|ability" to listOf("3")))
        val result=assertNotNull(context(latest).editingFeat(choice,change)).draft
        assertEquals(latest.copy(choices=latest.choices+("55|ability" to listOf("2"))),result)
        assertFalse("spells1" in result.choices)
    }

    @Test fun originAndNewFeatDoNotOverwriteEachOtherOrBypassAvailability() {
        val origin=choice.copy(key="originFeat")
        val pending=origin.editFeat("55",before)
        val current=context(before.copy(choices=mapOf("55|ability" to listOf("3"))))
        val next=assertNotNull(current.editingFeat(origin,pending))
        assertEquals(listOf("55"),next.picked("originFeat"))
        assertEquals(listOf("4"),next.picked("origin:55|ability"))
        assertEquals(listOf("3"),next.picked("55|ability"))
        assertNull(current.editingFeat(origin.copy(options=emptyList()),pending))
        assertNull(current.editingFeat(origin.copy(invalidOptions=mapOf("55" to "Недоступно")),pending))
    }
}
