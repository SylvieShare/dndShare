package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class CustomWeaponAttackTest {
    @Test
    fun aCustomWeaponUsesItsOwnedUidWithoutInventingACatalogueReference() {
        val sheet =
            CharacterSheet(
                "DND5",
                1,
                WireJson.parseToJsonElement(
                        """{"values":{"lvl":{"level":4},"STR":{"value":{"base":14}},"weapon":[{"uid":"custom","item_id":null,"override":{"name":"Авторский удар"},"proficient":true,"stat_suggest_id":1,"add_attacks":[{"count":1,"dice_id":"d4","type_suggest_id":1}]}]}}"""
                    )
                    .jsonObject,
                1,
            )
        val request =
            weaponAttackRequest(
                sheet,
                "custom",
                WeaponRollOptions(),
                emptyMap(),
                HandbookMetadata(),
            )
        assertEquals("custom", request.targetUid)
        assertEquals(4, request.bonus)
        assertNull(request.sourceItemId)
        assertTrue(request.weaponAttack)
    }

    @Test
    fun attackSourcesFollowAbilityProficiencyMagicThenEffects() {
        val sheet = CharacterSheet("DND5", 1, WireJson.parseToJsonElement(
            """
            {"values":{
              "lvl":{"level":4},
              "STR":{"value":{"base":16}},
              "weapon":[{"uid":"custom","override":{"name":"Авторский удар"},"proficient":true,
                "stat_suggest_id":1,"params":{"magic_bonus":1}}],
              "abilities_class":[{"id":123}]
            }}
            """.trimIndent(),
        ).jsonObject, 1)
        val feature = CatalogueItem(123, 8, "Боевой стиль", data = WireJson.parseToJsonElement(
            """{"derived_effects":[{"kind":"weapon_attack_bonus","value":-1}]}""",
        ).jsonObject)
        val weapon = assertNotNull(weaponReadout(sheet, sheet.values["weapon"].arrayValue()[0].jsonObject,
            mapOf(feature.id to feature), HandbookMetadata()))
        assertEquals(listOf(
            FormulaSource("Сила", "3"),
            FormulaSource("Владение", "2"),
            FormulaSource("Магия оружия", "1"),
            FormulaSource("Боевой стиль", "-1"),
        ), weapon.attackSources)
        assertEquals(5, weapon.attack)
        assertEquals(listOf(FormulaSource("Сила", "3"), FormulaSource("Магия оружия", "1")), weapon.damageSources)
    }
}
