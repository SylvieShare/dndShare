package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.preview.account.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*

class AccountTest {
    @Test fun storageLabels() {
        assertEquals("Неизвестно", formatBytes(null))
        assertEquals("0 Б", formatBytes(0))
        assertEquals("1,5 КБ", formatBytes(1536))
        assertEquals("4 ГБ", formatBytes(4294967296))
    }

    @Test fun guideLabelUsesSavedEditionInsteadOfCurrentAccount() {
        val editions = listOf(GameSource(1, "DND5e", listOf(Edition(2, 1, "2024"))))
        val row = GuideResult("character", "edition:2", "mobile", "completed", 42)
        assertEquals("D&D 5e · 2024", row.sourceLabel(editions))
        assertEquals("Источник недоступен", row.copy(sourceKey = "edition:8").sourceLabel(editions))
    }
}
