package ru.dndshare.preview

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.*
import ru.dndshare.client.session.*
import ru.dndshare.preview.sessions.*

class ReserveRenameTest {
    @Test fun protectsThePermanentTabAndConcurrentRenames() {
        val tab=ReserveTab("north","Север")
        assertFailsWith<IllegalArgumentException> { ReserveRename(ReserveArea.Overlay,ReserveTab(DefaultReserve,"Запас")) }
        val edit=ReserveRename(ReserveArea.Sidebar,tab)
        assertEquals(TextRange(0,5),edit.value.selection)
        for (text in listOf("","  "," Север ")) {
            edit.update(TextFieldValue(text))
            assertFalse(edit.changed(tab))
        }
        edit.update(TextFieldValue("Юг"))
        assertTrue(edit.changed(tab))
        assertFalse(edit.changed(tab.copy(name="Новая группа")))
        assertFalse(edit.changed(tab.copy(id="other")))
    }

    @Test fun limitsTheDraftWithoutSplittingUnicode() {
        val edit=ReserveRename(ReserveArea.Battle,ReserveTab("a","Бой"))
        val value="Я".repeat(254)+"🎲"
        edit.update(TextFieldValue(value,TextRange(value.length)))
        assertEquals(254,edit.value.text.length)
        assertEquals(TextRange(254),edit.value.selection)
        edit.update(TextFieldValue("Зал\nдворца"))
        assertEquals("Зал дворца",edit.value.text)
    }
}
