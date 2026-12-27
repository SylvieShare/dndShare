package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class CreationIndexTest {
    @Test fun changingBooksAndReplacingCatalogueInvalidatesIndexes() {
        val race=CatalogueItem(1,8,"Вид",contentSources=listOf(Book(7,"Книга")))
        val hidden=race.copy(id=2,hidden=true)
        val draft=CreationDraft(selected=mapOf("race" to 1L,"other" to 2L))
        val first=CreationContext(draft,listOf(race,hidden),HandbookMetadata(),buildJsonObject {})
        assertEquals(race,first.item("race"))
        assertNull(first.item("other"))
        val renamed=first.copy(draft=draft.copy(name="Ника"))
        assertSame(first.items,renamed.items)
        assertSame(first.catalogue,renamed.catalogue)
        val changed=first.copy(draft=draft.copy(contentSources=buildJsonObject {
            put("mode","selected");put("ids",JsonArray(listOf(JsonPrimitive(9))))
        }))
        assertNull(changed.item("race"))
        assertTrue(changed.catalogue.isEmpty())
        assertEquals("Другой",first.copy(allItems=listOf(race.copy(name="Другой"))).item("race")?.name)
    }

    @Test fun largeCatalogueIsNotScannedOnEveryKeystroke() {
        var reads=0
        val rows=object:AbstractList<CatalogueItem>() {
            override val size=10000
            override fun get(index:Int):CatalogueItem {
                reads++
                return CatalogueItem(index.toLong()+1,8,"Вид "+index)
            }
        }
        val ctx=CreationContext(CreationDraft(selected=mapOf("race" to 9999L)),rows,HandbookMetadata(),buildJsonObject {})
        val baseline=reads
        repeat(100) {
            val next=ctx.copy(draft=ctx.draft.copy(name="Герой "+it))
            assertEquals(9999L,next.item("race")?.id)
            assertTrue(next.boundFeatures(true,9999,null).isEmpty())
        }
        assertEquals(baseline,reads)
    }
}
