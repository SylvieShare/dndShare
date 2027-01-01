package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class CreationSourcesTest {
    private val sources = CatalogueScope(setOf(7), true).writeTo(JsonObject(emptyMap()))
    private val draft = CreationDraft(editionId = 1, selected = mapOf("race" to 15L), contentSources = sources)
    private val rows = listOf("legacy", "requires_adaptation", "native", "compatible").mapIndexed { i, status ->
        CatalogueItem(15L+i, 8, "Запись $i", contentSources = listOf(Book(7,"Книга")),
            compatibility = listOf(Compatibility(1,status),Compatibility(2,"native")))
    } + CatalogueItem(20, 8, "Личное", userId = 100, compatibility = listOf(Compatibility(1,"native")))
    private val ctx = CreationContext(draft,rows,HandbookMetadata(),JsonObject(emptyMap()))

    @Test fun importingVueDraftHonoursLegacyOptInAndBookRestrictions() {
        val raw = """{"version":"2014","name":"Мира","race":{"id":15},"contentSources":{"mode":"selected","ids":[7],"allowLegacy":true}}"""
        val restored = assertNotNull(ctx.priorDndDraft(raw, false))
        assertEquals(15L, restored.selected["race"])
        assertEquals(sources, restored.contentSources)
        assertFailsWith<IllegalArgumentException> { ctx.priorDndDraft(raw.replace("true","false"), false) }
        assertFailsWith<IllegalArgumentException> { ctx.priorDndDraft(raw.replace("[7]","[]"), false) }
    }

    @Test fun changingEditionOrVisibilityRefreshesChoicesWithoutChangingTheOriginal() {
        assertEquals(5,ctx.catalogue.size)
        val restricted = ctx.copy(draft = draft.copy(contentSources = CatalogueScope(setOf(7)).writeTo(sources)))
        assertEquals(listOf(17L,18L,20L), restricted.catalogue.map { it.id })
        assertNull(restricted.item("race"))
        assertTrue(restricted.refreshSelections().removed.any { "Запись 0" in it })
        assertEquals(15L,ctx.item("race")?.id)
        assertEquals(15L,restricted.copy(draft = restricted.draft.copy(editionId=2)).item("race")?.id)
        val empty = ctx.copy(draft = draft.copy(contentSources = CatalogueScope(emptySet(),true).writeTo(sources)))
        assertEquals(20L,empty.catalogue.single().id)
        assertEquals(empty.draft,WireJson.decodeFromString(CreationDraft.serializer(),WireJson.encodeToString(CreationDraft.serializer(),empty.draft)))
    }
}
