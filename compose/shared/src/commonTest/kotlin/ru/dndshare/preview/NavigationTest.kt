package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.client.model.*

class NavigationTest {
    @Test fun historyRejectsUntrustedRoutesAndPreservesBack() {
        val rendered = mutableListOf<String>()
        val nav = Navigation("/handbook") { rendered += it }
        nav.go("/handbook/objects/9")
        nav.go("/handbook/item/12")
        nav.back()
        assertEquals("/handbook/objects/9", nav.current)
        nav.restore("/handbook")
        nav.back()
        assertEquals("/", nav.current)
        nav.go("https://example.org")
        assertEquals("/", nav.current)
        assertFalse(nav.canGoBack)
    }

    @Test fun accountEditionTakesPrecedenceOverDefault() {
        val source = GameSource(1, "DND5e", listOf(Edition(2, 1, "2024"), Edition(1, 1, "2014")))
        assertEquals("2014", listOf(source).preferred(null)?.version)
        assertEquals("2024", listOf(source).preferred(GameContext(1, "", 2))?.version)
        assertTrue(privateRoute("/sessions/example"))
        assertTrue(privateRoute("/account"))
        assertFalse(privateRoute("/chars/new"))
        assertFalse(privateRoute("/char/public"))
    }
}
