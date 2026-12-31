package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.ListSelection
import ru.dndshare.preview.catalogue.recordNoun
import ru.dndshare.client.model.ItemType
import ru.dndshare.preview.catalogue.collectionGroups

class HandbookTest {
    @Test fun directCollectionInheritsBooksWithoutReplacingSharedSelections() {
        val link="/handbook/objects/8?sourceVersionId=2&group=lvl"
        val inherited=ListSelection.read(link).withDefaultBooks(setOf(7L,2L))
        val detail=inherited.route(8,2,"Гном",42)
        assertEquals("2,7",linkArgument(detail,"contentSourceIds"))
        assertEquals("lvl",linkArgument(detail,"group"))
        assertEquals("42",linkArgument(detail,"item"))
        for (explicit in listOf("book=4","contentSourceIds=4")) {
            assertEquals(setOf(4L),ListSelection.read("$link&$explicit").withDefaultBooks(setOf(2L)).books)
        }
        assertTrue(ListSelection.read(link).withDefaultBooks(emptySet()).books.isEmpty())
    }


    @Test fun cataloguePreservesFamiliesAndSkipsEmptyStoryFeatures() {
        val groups = collectionGroups(listOf(
            ItemType(8, "Расы"), ItemType(16, "Подрасы", 8), ItemType(23, "Варианты", 16),
            ItemType(17, "Подклассы"), ItemType(3, "Способности"), ItemType(18, "Сюжетные способности"), ItemType(5, "Заклинания")
        ))
        assertEquals(listOf("Основные разделы", "Способности и черты"), groups.map { it.first })
        assertEquals(listOf(8L, 23L, 5L), groups.first().second.map { it.id })
        assertEquals(4, groups.flatMap { it.second }.size)
    }

    @Test fun recordNounsFollowRussianCounts() {
        assertEquals(listOf("запись","записи","записей","записей","записей","запись","записи"),
            listOf(1,2,5,11,114,121,124).map(::recordNoun))
    }

    @Test fun ordinaryNestedCataloguesRemainConnected() {
        val groups = collectionGroups(listOf(ItemType(50,"Мир"),ItemType(51,"Города",50),ItemType(52,"Районы",51)))
        assertEquals(listOf(50L,51L,52L),groups.single().second.map { it.id })
    }

    @Test fun switchingEditionKeepsTheSelectedRecordAndFilterContext() {
        val original=ListSelection(setOf(7L,2L),buildJsonObject { put("ritual",false) },"classes.id")
        val collection=assertNotNull(appPath(original.route(5,1,"Лёд & огонь")))
        val detail=assertNotNull(appPath(original.route(5,1,"Лёд & огонь",24)))
        assertEquals("24",linkArgument(detail,"item"))
        assertEquals(collection,detail.pageKey)
        assertEquals(original,ListSelection.read(detail))
        assertEquals(detail,appPath(detail))
    }

    @Test fun removingOneFilterKeepsOtherFieldsAndTheBook() {
        val original=ListSelection(setOf(4L),JsonObject(emptyMap()),"lvl")
        val edited=original.toggle("classes.id",JsonPrimitive(12),false)
            .toggle("classes.id",JsonPrimitive(15),false)
            .toggle("ritual",JsonPrimitive(false),true)
            .toggle("classes.id",JsonPrimitive(12),false)
        val route=assertNotNull(appPath(edited.route(5,1,"Лёд & огонь")))
        assertEquals(edited,ListSelection.read(route))
        assertEquals("Лёд & огонь",linkArgument(route,"q"))
        assertEquals(original,edited.toggle("classes.id",JsonPrimitive(15),false).toggle("ritual",JsonPrimitive(false),true))
    }
}
