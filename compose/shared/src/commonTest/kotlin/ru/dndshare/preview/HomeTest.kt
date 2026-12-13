package ru.dndshare.preview

import kotlin.test.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class HomeTest {
    @Test fun followsWebBreakpoints() {
        assertTrue(HomeLayout(420f).stackedActions)
        assertFalse(HomeLayout(421f).stackedActions)
        assertEquals(235, HomeLayout(700f).guideHeight)
        assertEquals(250, HomeLayout(701f).guideHeight)
        assertTrue(HomeLayout(900f).stacked)
        assertFalse(HomeLayout(901f).stacked)
        assertTrue(HomeLayout(1101f).wideCards)
        assertEquals(76f, HomeLayout(1800f).headline)
    }

    @Test fun themeAndRoutes() {
        assertEquals(Color(0xff7c5ce2), DndColors.accent)
        assertEquals(1200.dp, DndSizes.desktop)
        assertEquals(listOf("/chars", "/chars/new", "/handbook", "/sessions"), features.map { it.path })
    }
}
