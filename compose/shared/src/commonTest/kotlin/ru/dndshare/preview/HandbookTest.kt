package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.client.model.ItemType
import ru.dndshare.preview.catalogue.collectionGroups

class HandbookTest {
    @Test fun cataloguePreservesFamiliesAndSkipsEmptyStoryFeatures() {
        val groups = collectionGroups(listOf(
            ItemType(8, "Расы"), ItemType(16, "Подрасы", 8), ItemType(23, "Варианты", 16),
            ItemType(3, "Способности"), ItemType(18, "Сюжетные способности"), ItemType(5, "Заклинания")
        ))
        assertEquals(listOf("Основные разделы", "Способности и черты", "Расы"), groups.map { it.first })
        assertEquals(listOf(8L, 16L, 23L), groups.last().second.map { it.id })
        assertEquals(5, groups.flatMap { it.second }.size)
    }
}
