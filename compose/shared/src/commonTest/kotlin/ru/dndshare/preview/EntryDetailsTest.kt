package ru.dndshare.preview

import androidx.compose.ui.text.TextLinkStyles
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.preview.catalogue.describeEntry

class EntryDetailsTest {
    @Test fun resolvesNestedReferencesOnlyWhereVisible() {
        val fields = Json.parseToJsonElement("""[
            {"key":"gear","name":"Снаряжение","type":"object_array","fields":[
                {"key":"type","type":"item","name":"Тип"},
                {"key":"languages","type":"suggest_array","suggest_type_id":4,"name":"Языки"},
                {"key":"active","type":"boolean","name":"Активно"},
                {"key":"hidden","type":"item","show_on":{"key":"active","value":true}}
            ]},
            {"key":"list","type":"item_array","name":"Класс","show_on":{"key":"choices","value":[4,5]}}
        ]""")
        val data = Json.parseToJsonElement("""{
            "gear":[{"type":{"id":12},"languages":[9,"8"],"active":false,"hidden":777}],
            "choices":[1,4],"list":[7,{"id":11}]
        }""").jsonObject
        val rows = describeEntry(fields, data)
        assertEquals(listOf(12L, 7L, 11L), rows.mapNotNull { it.item })
        assertEquals(listOf(4L to 9L, 4L to 8L), rows.mapNotNull { it.suggest })
        assertEquals("Нет", rows.single { it.title == "Активно" }.text)
        assertEquals(1, rows.single { it.title == "Тип" }.depth)
    }

    @Test fun richNodesHaveBoundedPayloadsAndSafeTargets() {
        val target = decodePayload("%7B%22formula%22%3A%222%D0%BA6%2B1%22%7D")!!
        assertEquals("roll:2к6+1", inlineTarget("dice", target))
        assertEquals("/handbook/item/42", inlineTarget("item", decodePayload("""{"id":42}""")!!))
        assertNull(inlineTarget("item", decodePayload("""{"id":"../../admin"}""")!!))
        assertNull(decodePayload("%FF"))
        assertNull(decodePayload("[".repeat(4097)))
        val text = annotatedDescription("""<p>А <b>текст</b>&nbsp;Ё</p><script>hidden</script><a href="https://evil.invalid">текст</a>""",
            TextLinkStyles()) {}
        assertEquals("А текст\u00a0Ё\nтекст", text.text)
        assertTrue(text.getLinkAnnotations(0, text.length).isEmpty())
    }
}
