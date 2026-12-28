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
        assertEquals("1,01 КБ",formatBytes(1034))
        assertEquals("11,7 КБ",formatBytes(12000))
        assertEquals("101 КБ",formatBytes(100*1024L+512))
        assertEquals("1024 КБ",formatBytes(1024*1024L-1))
        assertEquals("8388608 ТБ",formatBytes(Long.MAX_VALUE))
        assertEquals("Неизвестно",formatBytes(-1))
    }

    @Test fun storageSharesDistinguishSmallNonzeroFilesFromZero() {
        assertEquals("0%",usagePercent(0,0))
        assertEquals("100%",usagePercent(20,20))
        assertEquals("50%",usagePercent(10,20))
        assertEquals("33,3%",usagePercent(1,3))
        assertEquals("<0,1%",usagePercent(1,Long.MAX_VALUE))
        assertEquals(">99,9%",usagePercent(Long.MAX_VALUE-1,Long.MAX_VALUE))
    }

    @Test fun uploadDateUsesTheDeviceDayAfterConvertingTheInstant() {
        assertEquals("2 янв. 2026 г., 01:15",storageDate("2026-01-01T22:15:00Z") {
            assertEquals(1767305700.0,it)
            "02.01.2026, 01:15:00"
        })
        assertEquals("",storageDate("not-a-date") { error("invalid date") })
    }

    @Test fun guideLabelUsesSavedEditionInsteadOfCurrentAccount() {
        val editions = listOf(GameSource(1, "DND5e", listOf(Edition(2, 1, "2024"))))
        val row = GuideResult("character", "edition:2", "mobile", "completed", 42)
        assertEquals("D&D 5e · 2024", row.sourceLabel(editions))
        assertEquals("Источник недоступен", row.copy(sourceKey = "edition:8").sourceLabel(editions))
    }
}
