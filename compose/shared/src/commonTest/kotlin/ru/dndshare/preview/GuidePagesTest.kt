package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.preview.characters.*

class GuidePagesTest {
    @Test fun anEditorSuppressesDelayedAndResizeToursOnlyUntilTheNextVisit() {
        val delayed=GuideVisit()
        assertTrue(delayed.begin())
        assertTrue(delayed.mayPresent())
        delayed.editorOpened()
        assertFalse(delayed.mayPresent())
        assertFalse(delayed.begin())
        val editing=GuideVisit()
        editing.editorOpened()
        assertFalse(editing.begin())
        val next=GuideVisit()
        assertTrue(next.begin())
        assertFalse(next.begin())
        assertTrue(next.mayPresent())
    }

    @Test fun sheetSectionsUseExistingTabsAndKeepDesktopStatsOnTheSide() {
        for (wide in listOf(false,true)) {
            val pages=sheetPages("DND5",wide,!wide)
            val actual=availableSheetTabs(true,wide,false,"Stats").map { it.name }
            assertTrue(pages.mapNotNull { it.tab }.all { it in actual })
            assertTrue(pages.any { it.target == CalculatorTarget })
            assertEquals(wide,pages.any { it.target == "sheet-stats" })
            assertTrue(pages.any { it.tab == SheetTab.Personality.name })
            assertEquals("sheet-settings",pages.last().target)
        }
        for(template in listOf("CYBERPUNK_RED","VTM20")) {
            val pages=sheetPages(template,false,true)
            assertEquals(3,pages.size)
            assertTrue(pages.none { it.tab!=null || it.target == CalculatorTarget })
        }
    }

    @Test fun sessionWalkthroughCannotEnterAnEditorOrOfferRestrictedControls() {
        for(phone in listOf(false,true)) {
            val master=sessionPages(true,false,false,phone)
            assertTrue(master.all { it.tab == null })
            assertTrue(master.map { it.target }.containsAll(listOf("session-story","session-combat","session-map",
                "session-world","session-materials","session-journal","session-events","session-timers","session-settings")))
            for(character in listOf(false,true))for(chapter in listOf(false,true)){
                val player=sessionPages(false,character,chapter,phone)
                val targets=player.map { it.target }
                assertEquals(character,"session-exchange" in targets)
                assertEquals(chapter,"session-chapter" in targets)
                assertTrue(player.all { it.tab == null || it.tab == "Партия" })
                assertTrue(targets.none { it in setOf("session-settings","session-story","session-inventory","session-screen","session-reserve","session-map","session-world") })
                assertEquals("session-guide",targets.last())
            }
        }
    }
}
