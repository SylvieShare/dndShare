package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.preview.characters.*

class PrintableTest {
    @Test fun neverInterpretUserMarkup() {
        val html = printDocument("<img src='http://outside'>", listOf(
            PrintSection("А & Б", listOf("Имена" to "</td></tr><script>alert('a')</script>"))))
        assertFalse("<img" in html)
        assertFalse("<script" in html)
        assertContains(html, "А &amp; Б")
        assertContains(html, "default-src 'none'")
        assertContains(html, "&lt;script&gt;")
    }
}
