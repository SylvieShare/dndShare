package ru.dndshare.client

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.testing.canonicalRules

class VerifiedRulesTest {
    private val first = "81ad3435-6711-4883-9935-ea7bdda9954f"
    private val second = "23acd305-747a-44af-9d8c-a297a064ddb1"

    private fun equipment(item: String, slot: String = item, selected: String = item): JsonElement {
        val raw = Json.parseToJsonElement("""{
          "packed":{"items":{"sections":[{"items":[{"uid":"other"},{"uid":"$item"}],"slots":{"$slot":2}}]}},
          "ready":{"weapon":[{"uid":"$second"}]},"id":"$selected"
        }""")
        return canonicalRules("equipment", raw)
    }

    @Test fun changingGeneratedIdsPreservesReferencesButNotBrokenLinks() {
        val other = "e43139f2-4c28-450d-9427-e90e8fa6c626"
        val expected = equipment(first)
        assertEquals(expected,equipment(other))
        assertNotEquals(expected,equipment(other,slot=first))
        assertNotEquals(expected,equipment(other,selected=second))
        assertFailsWith<IllegalArgumentException> { equipment(second) }
        assertFailsWith<IllegalArgumentException> { equipment(first,selected="@item-0") }
    }
}
