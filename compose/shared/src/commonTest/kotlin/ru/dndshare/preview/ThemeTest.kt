package ru.dndshare.preview

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class ThemeTest {
    @Test fun themeUsesProductTokens() {
        assertEquals(Color(0xff7c5ce2), DndColors.accent)
        assertEquals(1200.dp, DndSizes.desktop)
    }
}
