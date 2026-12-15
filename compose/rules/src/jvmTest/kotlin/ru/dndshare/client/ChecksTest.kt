package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.WireJson

class ChecksTest {
    @Test fun skillRankAndManualModeArePreserved() {
        val document = WireJson.parseToJsonElement("""{"values":{"lvl":{"level":5},"DEX":{
            "value":{"base":16},"save_up":true,"skills":{"4":{"up":2,"roll_mode":"advantage"}}
        }}}""").jsonObject
        val derived = DndDerivedValues(CharacterSheet("DND5", 1, document, 1), emptyMap()).tested()
        val dex = derived.checks("DEX")
        assertEquals(3, dex.ability.bonus)
        assertEquals(6, dex.save.bonus)
        val stealth = dex.skills.single { it.skill == 4L }
        assertEquals(9, stealth.bonus)
        assertEquals(2, rollSheet(stealth, derived).rolls.size)
        assertEquals(18, listOf("STR","DEX","CON","INT","WIS","CHA").sumOf { derived.checks(it).skills.size })
    }
}
