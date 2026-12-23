package ru.dndshare.client

import kotlin.test.assertEquals
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class AbilityPresentationTest {
    @Test
    fun progressionUsesTheCurrentLevelAndPrefersExplicitLabels() {
        val data = WireJson.parseToJsonElement("""
            {
              "display_scaling":[{"level":9,"label":"Мастер"},{"level":7,"label":"Эксперт"}],
              "weapon_damage":[{"level":3,"dice_count_level_divisor":2,"dice":"d6"},
                               {"level":5,"dice_count":1,"dice":"d4"}],
              "scaling":[{"level":1,"value":"+2"}]
            }
        """.trimIndent()).jsonObject
        assertEquals("+2", abilityScalingLabel(data, 2))
        assertEquals("2к6", abilityScalingLabel(data, 3))
        assertEquals("3к6 + 1к4", abilityScalingLabel(data, 5))
        assertEquals("Эксперт", abilityScalingLabel(data, 8))
        assertEquals("Мастер", abilityScalingLabel(data, 9))
    }
}
