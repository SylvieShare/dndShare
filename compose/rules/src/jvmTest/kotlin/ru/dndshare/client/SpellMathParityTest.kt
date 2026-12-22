package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import org.junit.Test
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class SpellMathParityTest {
    @Test
    fun scaledTypedDamageHealingAndGrantedAbilitiesMatchTheActualWebCalculator() {
        val source =
            javaClass.classLoader!!
                .getResourceAsStream("character-rules.json")!!
                .bufferedReader()
                .use { it.readText() }
        val cases =
            WireJson.parseToJsonElement(source)
                .jsonObject["cases"]
                .arrayValue()
                .map { it.objectValue() }
                .filter { it.text("kind") == "spellMath" }
        assertEquals(11, cases.size)
        for (case in cases) {
            val items =
                case["catalogue"]
                    .arrayValue()
                    .map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }
                    .associateBy { it.id }
            val metadata =
                WireJson.decodeFromJsonElement<HandbookMetadata>(case.getValue("metadata"))
            val sheet =
                CharacterSheet(
                    "DND5",
                    1,
                    buildJsonObject { put("values", case.getValue("values")) },
                    1,
                )
            val readout = spellReadout(sheet, "spell", items, metadata, testBook(sheet,items).getValue("spell"))
            val options = WireJson.decodeFromJsonElement<SpellRollOptions>(case.getValue("options"))
            val rule = spellRuleOptions(readout.item).first { it.key == options.optionKey }
            val terms = spellRollTerms(readout, rule, options, metadata)
            val actual = buildJsonObject {
                put("ability", readout.ability)
                put("modifier", readout.modifier)
                put("attack", readout.attack)
                put("save", readout.save)
                put(
                    "terms",
                    JsonArray(
                        terms.map {
                            buildJsonObject {
                                put("expression", it.expression)
                                put("label", it.label)
                                put("color", it.color)
                            }
                        }
                    ),
                )
            }
            assertEquals(case["expected"], actual, case.text("name"))
        }
    }

    @Test
    fun scalingAddonIsOneTypedStepAndDoesNotRepeatTheBaseModifier() {
        val data = WireJson.parseToJsonElement("""
            {"lvl":2,"damage":{"scaling":"slot","scaling_step":2,"add_mod":true,
                "dices":[{"dice_id":"d8","count":1,"type":5}],
                "addon":[{"dice_id":"d8","count":1,"type":5}]}}
        """).jsonObject
        val readout = SpellReadout(CatalogueItem(5, 5, "Божественное оружие", data = data),
            JsonObject(emptyMap()), null, 5, 2, 4, 12, 4, SpellModifiers(0, ""))
        val option = spellRuleOptions(readout.item).single()
        val force = Suggest(5, 12, "Силовым полем", color = "#a45cff")
        val metadata = HandbookMetadata(suggests = mapOf("12" to listOf(force)))
        val step = spellScalingTerms(option, metadata)
        assertEquals(listOf(SheetDamageTerm("1d8", force.value, "#a45cff")), step)
        for ((circle, expected) in mapOf(2 to "1d8", 3 to "1d8", 4 to "2d8", 5 to "2d8", 6 to "3d8")) {
            val terms = spellRollTerms(readout, option, SpellRollOptions(kind = "damage", castLevel = circle), metadata)
            assertEquals(listOf(expected, "2"), terms.map { it.expression })
        }
    }

    @Test
    fun capsThresholdsFlatBonusesAndProjectileCountsKeepIndependentProgressions() {
        fun rule(json: String) = WireJson.parseToJsonElement(json).jsonObject
        val capped = rule("""{"scaling":"slot","scaling_step":1,"scaling_max_steps":2,
            "addon":[{"bonus":10},{"dice_id":"d4","count":2,"bonus":-1}]}""")
        assertEquals(2, spellScalingSteps(capped, 1, 7, 17))
        assertEquals(listOf("10", "2d4", "-1"),
            spellScalingTerms(SpellRuleOption("heal", "heal", "Лечение", capped), HandbookMetadata()).map { it.expression })
        val explicit = rule("""{"scaling":"slot","scaling_levels":[{"level":3},{"level":5},{"level":7}],
            "instances":3,"addon_instances":1}""")
        assertEquals(listOf(3, 4, 4, 5, 5, 6), (2..7).map { spellInstances(explicit, 2, it, 1) })
        val cantrip = rule("""{"scaling":"cantrip","instances":1,"addon_instances":1}""")
        assertEquals(listOf(1, 2, 3, 4), listOf(1, 5, 11, 17).map { spellInstances(cantrip, 0, 0, it) })
    }
}
