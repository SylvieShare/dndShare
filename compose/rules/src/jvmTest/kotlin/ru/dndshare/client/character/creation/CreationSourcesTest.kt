package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class CreationSourcesTest {
    private val sources = CatalogueScope(setOf(7), true).writeTo(JsonObject(emptyMap()))
    private val draft = CreationDraft(editionId = 1, selected = mapOf("race" to 17L), contentSources = sources)
    private val rows = listOf("legacy", "requires_adaptation", "native", "compatible").mapIndexed { i, status ->
        CatalogueItem(15L+i, 8, "Запись $i", contentSources = listOf(Book(7,"Книга")),
            compatibility = listOf(Compatibility(1,status),Compatibility(2,"native")))
    } + CatalogueItem(20, 8, "Личное", userId = 100, compatibility = listOf(Compatibility(1,"native")))
    private val ctx = CreationContext(draft,rows,HandbookMetadata(),JsonObject(emptyMap()))

    @Test fun importingVueDraftRetainsPreferenceWithoutSelectingAnObsoleteRace() {
        val raw = """{"version":"2014","name":"Мира","race":{"id":17},"contentSources":{"mode":"selected","ids":[7],"allowLegacy":true}}"""
        val restored = assertNotNull(ctx.priorDndDraft(raw, false))
        assertEquals(17L, restored.selected["race"])
        assertEquals(sources, restored.contentSources)
        assertFailsWith<IllegalArgumentException> { ctx.priorDndDraft(raw.replace("17","15"), false) }
        assertFailsWith<IllegalArgumentException> { ctx.priorDndDraft(raw.replace("[7]","[]"), false) }
    }

    @Test fun onlyFeatureChoicesCanIncludeLegacySpells() {
        val feature = CatalogueItem(40,3,"Дар",data=Json.parseToJsonElement("""
            {"race_ids":[17],"choices":[{"key":"gift","source":"item","from_item_type_id":5,
             "count":1,"item_filter":{"lvl":0},"grant_spells":true}]}
        """).jsonObject)
        val spell = rows.first().copy(id=41,typeId=5,data=Json.parseToJsonElement("""{"lvl":0,"classes":[{"id":51}]}""").jsonObject)
        val pool = ctx.copy(allItems = rows + feature + spell + spell.copy(id=42,compatibility=listOf(Compatibility(1,"native"))))
        assertFalse(pool.catalogue.any { it.id == 41L })
        fun options(c: CreationContext) = creationChoices(c,1).single { it.key == "40|gift" }.options.map { it.first }.toSet()
        assertEquals(setOf("41","42"),options(pool))
        val strict = pool.copy(draft=draft.copy(contentSources=CatalogueScope(setOf(7)).writeTo(sources)))
        assertEquals(setOf("42"),options(strict))
        val picked = pool.copy(draft = draft.copy(choices = mapOf("40|gift" to listOf("41"))))
        assertEquals(listOf("41"),picked.refreshSelections().draft.choices["40|gift"])
        val refreshed = picked.copy(draft = picked.draft.copy(contentSources = strict.draft.contentSources)).refreshSelections()
        assertTrue(refreshed.draft.choices["40|gift"].isNullOrEmpty())
        assertEquals(17L,refreshed.draft.selected["race"])
    }

    @Test fun changingEditionOrVisibilityRefreshesChoicesWithoutChangingTheOriginal() {
        assertEquals(3,ctx.catalogue.size)
        val restricted = ctx.copy(draft = draft.copy(contentSources = CatalogueScope(setOf(7)).writeTo(sources)))
        assertEquals(listOf(17L,18L,20L), restricted.catalogue.map { it.id })
        assertEquals(17L, restricted.item("race")?.id)
        assertEquals(17L,ctx.item("race")?.id)
        assertEquals(4,restricted.copy(draft = restricted.draft.copy(editionId=2)).catalogue.size)
        val empty = ctx.copy(draft = draft.copy(contentSources = CatalogueScope(emptySet(),true).writeTo(sources)))
        assertEquals(20L,empty.catalogue.single().id)
        assertTrue(empty.refreshSelections().removed.any { "Запись 2" in it })
        assertEquals(empty.draft,WireJson.decodeFromString(CreationDraft.serializer(),WireJson.encodeToString(CreationDraft.serializer(),empty.draft)))
    }
}
