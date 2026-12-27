package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.catalogue.*

class CombatEditorTest {
    private fun obj(text:String) = Json.parseToJsonElement(text).jsonObject
    private val rule = obj("""{"key":"extra","dice":"d6","dice_count":1,"label":"Удар","extension":7}""")
    private fun owner(vararg rules:JsonObject) = buildJsonObject { put("weapon_damage",JsonArray(rules.toList())) }

    @Test fun previewMatchesTheCharacterPanelAndWeaponRollAtEveryLevel() {
        val scaled = damageMode(rule,true)
        assertFalse("dice_count" in scaled)
        assertEquals(rule,damageMode(scaled,false))
        assertEquals((1..19 step 2).map { it to (it+1)/2 },damageSteps(scaled))
        val data = JsonObject(owner(scaled) + ("sheet_widgets" to JsonArray(listOf(
            obj("""{"key":"bonus","kind":"metric","value_source":"weapon_damage","weapon_damage_key":"extra"}"""),
            obj("""{"key":"bonus","kind":"note","description":"Раз в ход"}""")))))
        assertNull(combatIssue(data))
        val items = mapOf(10L to CatalogueItem(10,3,"Удар",data=data))
        for (level in 1..20) {
            val sheet = CharacterSheet("DND5",1,obj("""{"values":{"abilities_race":[{"id":10}],"lvl":{"level":$level}}}"""),1)
            val count = damageSteps(scaled).last { it.first<=level }.second
            val panel = featureWidgets(sheet,items).single()
            assertEquals(count.toString()+"к6",panel.value)
            assertEquals(1,panel.notes.size)
            assertEquals(count,matchingWeaponDamageRules(sheet,items,"",true,false,true).single()["dice_count"].number())
        }
    }

    @Test fun scalingRoundDownAndUnlockAreRespected() {
        val scaled = obj("""{"dice":"d8","level":5,"dice_count_level_divisor":2,"dice_count_rounding":"down"}""")
        assertEquals(5 to 2,damageSteps(scaled).first())
        assertEquals(6 to 3,damageSteps(scaled)[1])
    }

    @Test fun dependenciesCannotLoopOrDangle() {
        fun link(id:String,parent:String)=obj("""{"key":"$id","requires_damage_key":"$parent","dice":"d4","dice_count":1}""")
        val child = link("child","extra")
        assertNull(combatIssue(owner(rule,child)))
        assertNotNull(combatIssue(owner(child)))
        assertNotNull(combatIssue(owner(link("child","child"))))
        assertNotNull(combatIssue(owner(child,link("extra","middle"),link("middle","child"))))
        assertNotNull(combatIssue(owner(rule,rule)))
    }

    @Test fun resourcesAndWidgetModeChangesPreserveOnlyCompatibleValues() {
        val paid = changedField(rule,3,"weapon_damage.uses_resource",JsonPrimitive(true))
        assertNotNull(combatIssue(owner(paid)))
        assertNull(combatIssue(JsonObject(owner(paid)+("max_use" to JsonPrimitive(3)))))
        val tooMany = JsonObject(paid+("resource_units_max" to JsonPrimitive(21)))
        assertNotNull(combatIssue(JsonObject(owner(tooMany)+("max_use" to JsonPrimitive(3)))))
        assertEquals(rule,changedField(tooMany,3,"weapon_damage.uses_resource",JsonPrimitive(false)))
        val toggle = obj("""{"kind":"toggle","status_effect_key":"active","value_source":"weapon_damage","weapon_damage_key":"extra","description":"A"}""")
        val note = changedField(toggle,3,"sheet_widgets.kind",JsonPrimitive("note"))
        assertEquals(obj("""{"kind":"note","description":"A"}"""),note)
        assertFalse(combatVisible("sheet_widgets.value_source",note))
        assertNotNull(combatIssue(obj("""{"defenses":[{"kind":"resistance"}]}""")))
        assertNotNull(combatIssue(obj("""{"roll_triggers":[{"use_key":"gone"}]}""")))
    }
}
