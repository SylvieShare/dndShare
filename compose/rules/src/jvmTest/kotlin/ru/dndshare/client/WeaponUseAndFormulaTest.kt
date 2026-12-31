package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import org.junit.Test
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class WeaponUseAndFormulaTest {
    private fun obj(raw: String) = WireJson.parseToJsonElement(raw).jsonObject

    @Test
    fun richFormulaMatchesActualWebResultsAndMissingVariables() {
        val source =
            javaClass.classLoader!!
                .getResourceAsStream("character-rules.json")!!
                .bufferedReader()
                .use { it.readText() }
        val cases =
            obj(source)["cases"]
                .arrayValue()
                .map { it.objectValue() }
                .filter { it.text("kind") == "richFormula" }
        assertEquals(8, cases.size)
        for (case in cases) {
            val expected = case["expected"].objectValue()
            val context =
                case["context"].objectValue().mapValues {
                    it.value.objectValue()["value"]!!.jsonPrimitive.double
                }
            if (expected.text("error").isNotEmpty())
                assertFails(case.text("name")) { richFormula(case.text("formula"), context) }
            else {
                val result = richFormula(case.text("formula"), context)
                assertEquals(
                    expected["value"].takeUnless { it == JsonNull }?.jsonPrimitive?.double,
                    result.value,
                    case.text("name"),
                )
                assertEquals(
                    expected["variables"].arrayValue().map { it.jsonPrimitive.content }.toSet(),
                    result.variables,
                )
            }
        }
    }

    @Test
    fun weaponUsePaysOnceAndSnapshotsIndependentSteps() {
        val sheet =
            CharacterSheet(
                "DND5",
                1,
                obj(
                    """{"values":{"lvl":{"level":3},"STR":{"value":{"base":14}},"weapon":[{"uid":"spear","item_id":1,"magic_item_id":2,"params":{"magic":{"remaining":2}}}]}}"""
                ),
                1,
            )
        val base =
            CatalogueItem(
                1,
                1,
                "Копьё",
                data = obj("""{"attacks":[{"count":1,"dice_id":"d6","type":1}],"tags":[6]}"""),
            )
        val magic =
            CatalogueItem(
                2,
                19,
                "Копьё молнии",
                data =
                    obj(
                        """{"weapon":{"base_item_id":1},"attunement":"none","max_use":2,"weapon_uses":[{"key":"lightning","title":"Молния","attack_mode":"thrown","range_ft":120,"resource_cost":1,"steps":[{"key":"line","title":"Линия","kind":"damage","dice":"d6","dice_count":4,"damage_type":2,"save":{"ability":2,"dc":13,"half":true},"area":{"shape":"line","width_ft":5}},{"key":"hit","title":"Попадание","kind":"weapon_damage","dice":"d6","dice_count":4,"damage_type":2}]}]}"""
                    ),
            )
        val items = mapOf(1L to base, 2L to magic)
        val metadata =
            HandbookMetadata(
                suggests =
                    mapOf(
                        "12" to listOf(Suggest(1, 12, "Колющий"), Suggest(2, 12, "Электричество"))
                    )
            )
        // An area roll and a hit share one paid weapon use, regardless of which is resolved first.
        for (areaFirst in listOf(true, false)) {
            var current = sheet
            fun resolveArea() {
                val derived = DndDerivedValues(current, items, metadata)
                val event = weaponUseState(current, "spear")
                val step = derived.weaponStepPlan("spear", "lightning", "line", event.text("id"))
                assertEquals(if (areaFirst) 1 else 0, step.cost)
                val result = rollSheet(step.request, derived)
                val damage = step.damageEvent(result)
                assertEquals("dice_roll", damage.type)
                assertEquals(step.event.text("id"), damage.data.text("weaponUseId"))
                assertEquals("line", damage.data.text("stepKey"))
                assertEquals(JsonPrimitive(true), damage.data["damageRoll"])
                assertEquals(diceResultData(result), damage.data["result"])
                assertEquals(obj("""{"itemId":2,"name":"Копьё молнии","instanceUid":"spear"}"""), damage.data["source"])
                assertEquals(obj("""{"ability":2,"dc":13,"onSuccess":"half","results":[]}"""), damage.data["savingThrow"])
                assertTrue(listOf(damage).eventMetadata(null).isEmpty())
                val patches = step.resolve(current, result)
                current = current.copy(data = applySheetPatches(current.data, patches))
                assertFails { step.resolve(current, result) }
                val updated = weaponUseState(current, "spear")
                assertEquals(result.total / 2, updated["steps"].arrayValue()[0].objectValue()["half_result"].number())
            }
            fun resolveHit() {
                val id = weaponUseState(current, "spear").text("id")
                val options = WeaponRollOptions(useKey = if (id.isEmpty()) "lightning" else "", useEventId = id,
                    hitStep = "hit", critical = true)
                val hit = weaponDamagePlan(current, "spear", options, items, metadata)
                val result = rollSheet(hit.request, DndDerivedValues(current, items, metadata))
                current = current.copy(data = applySheetPatches(current.data, hit.resultPatches(current, "spear", true, result)))
            }
            if (areaFirst) resolveArea() else resolveHit()
            assertEquals(1, resourceControls(current, items).single().value)
            if (areaFirst) resolveHit() else resolveArea()
            assertEquals(1, resourceControls(current, items).single().value)
            val event = weaponUseState(current, "spear")
            assertTrue(event["steps"].arrayValue().all { it.objectValue().text("status") == "rolled" })
            val completed = current.finishWeaponUse("spear", event.text("id"))
            current = current.copy(data = applySheetPatches(current.data, listOf(completed)))
            assertFails { current.finishWeaponUse("spear", event.text("id")) }
            assertEquals(null, weaponUseRules(current, "spear", items).single().error)
        }
        val resources = resourceControls(sheet, items)
        val bound = WeaponPanelResources(magic, resources)
        assertEquals(resources, bound["use:lightning"])
        assertTrue(bound.unassigned.isEmpty())
        val source = magic.copy(data = obj("""{"status_effects":[{"key":"terror","effect":{"id":4615}}],
            "feature_actions":[{"key":"terror","uses_resource":true,"resource_cost":1}]}"""))
        val links = WeaponPanelResources(source, resources)
        assertEquals(resources, links["effects"])
        assertTrue(links["action:terror"].isEmpty())
        assertTrue(links.unassigned.isEmpty())
        val attunement = magic.copy(data = JsonObject(magic.data + ("attunement" to JsonPrimitive("required"))))
        val attuned = listOf(attunePatch(sheet, "spear", items + (2L to attunement), true))
        val tuned = sheet.copy(data = applySheetPatches(sheet.data, attuned))
        assertEquals(JsonPrimitive(true), inventoryInstances(tuned).first().first["params"].objectValue()["magic"].objectValue()["attuned"])
        val moved = tuned.copy(data = applySheetPatches(tuned.data,
            tuned.returnAttackToBag("spear")))
        assertTrue(moved.values["weapon"].arrayValue().isEmpty())
        val carried = requireNotNull(inventoryEntry(moved.values["items"].objectValue(), "spear"))
        assertEquals(tuned.values["weapon"].arrayValue().first().objectValue()["params"], carried["params"])
        assertEquals(2L, carried["magic_item_id"].referenceId())
        val direct = weaponDamagePlan(sheet, "spear", WeaponRollOptions(useKey = "lightning"), items, metadata)
        assertEquals(listOf("Оружие", "Сила", "Молния"), direct.preview.map { it.source })
        assertEquals(listOf("1d6", "2", "4d6"), direct.preview.map { it.expression.substringBefore('{') })
        val critical = weaponDamagePlan(sheet, "spear", WeaponRollOptions(useKey = "lightning", critical = true), items, metadata)
        assertEquals(listOf("2d6", "2", "8d6"), critical.preview.map { it.expression.substringBefore('{') })
        assertEquals(2, resourceControls(sheet, items).single().value, "Opening the menu is read-only")
        val directResult = rollSheet(direct.request, DndDerivedValues(sheet, items, metadata))
        val afterHit = sheet.copy(data = applySheetPatches(sheet.data, direct.resultPatches(sheet, "spear", false, directResult)))
        assertEquals(1, resourceControls(afterHit, items).single().value)
        val directEvent = weaponUseState(afterHit, "spear")
        assertEquals("rolled", directEvent["steps"].arrayValue().last().objectValue().text("status"))
        assertEquals("pending", directEvent["steps"].arrayValue().first().objectValue().text("status"))
        assertFails { weaponDamagePlan(afterHit, "spear", WeaponRollOptions(useEventId = directEvent.text("id"), hitStep = "hit"), items, metadata) }
        val plan = startWeaponUse(sheet, "spear", "lightning", items, metadata)
        var next = sheet.copy(data = applySheetPatches(sheet.data, plan.patches))
        next =
            next.copy(
                data =
                    applySheetPatches(next.data, listOf(weaponUsePatch(next, "spear", plan.event)))
            )
        assertEquals(1, resourceControls(next, items).single().value)
        assertFails { startWeaponUse(next, "spear", "lightning", items, metadata) }
        val first = plan.event["steps"].arrayValue()[0].objectValue()
        assertEquals(120, first["area"].objectValue()["length_ft"].number())
        val result = SheetRollResult("Линия", "normal", listOf(2, 2, 2, 2), null, 0, total = 8)
        val rolled = completeWeaponUseStep(plan.event, "line", result, false)
        assertEquals(4, rolled["steps"].arrayValue()[0].objectValue()["half_result"].number())
        assertFails { completeWeaponUseStep(rolled, "line", result, false) }
        val missed = completeWeaponUseStep(rolled, "hit", null, false)
        assertEquals("missed", missed["steps"].arrayValue()[1].objectValue().text("status"))
        assertEquals(1, resourceControls(next, items).single().value)
    }
}
