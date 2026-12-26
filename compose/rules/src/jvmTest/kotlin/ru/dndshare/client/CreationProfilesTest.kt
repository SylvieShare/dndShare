package ru.dndshare.client

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*
import ru.dndshare.client.red.*

class CreationProfilesTest {
    private fun profile(name: String) = WireJson.parseToJsonElement(
        File(System.getProperty("creation.profiles"), "$name.json").readText()
    ).jsonObject

    @Test fun allStartingProfilesResolveFromTheCatalogue() {
        val rules = profile("creation")
        val equipment = rules.getValue("equipment").jsonObject
        for (key in equipment.keys) {
            val item = CatalogueItem(1, 9, key)
            val draft = CreationDraft(selected = mapOf("charClass" to item.id))
            val ctx = CreationContext(draft, listOf(item), HandbookMetadata(), rules)
            assertNotNull(equipmentPlan(ctx), key)
            for (alias in rules["aliases"].objectValue()[key].arrayValue()) {
                assertEquals(key, ctx.classRuleKey(item.copy(name = alias.jsonPrimitive.content.uppercase() + " (2014)")))
            }
            assertTrue(ctx.startingFunds()["gold"].number() > 0, key)
        }
    }

    @Test fun switchingAssignmentsKeepsEqualRollsDistinct() {
        val draft = CreationDraft(method = "roll", rolls = List(6) { listOf(1, 3, 4, 5) })
        val assigned = draft.assignScore("DEX", 1).assignScore("STR", 0).assignScore("STR", 1)
        assertEquals(mapOf("DEX" to 0, "STR" to 1), assigned.assignments)
        assertEquals(listOf(12, 12), creationScores(assigned).values.toList())
    }

    @Test fun rolesAndRecipesFollowTheExportedProfiles() {
        val core = RedCore(profile("red"))
        for (role in core.roles) for (method in listOf("complete", "streetrat", "edgerunner")) {
            val draft = RedDraft().role(role.text("key")).method(method)
            assertEquals(core.stats.size, core.attributes(draft).size)
            assertTrue(core.ranks(draft).isNotEmpty())
            assertEquals(role, core.template(draft))
        }
        val doctor = RedDraft(role = "medtech", roleChoices = JsonObject(emptyMap()))
        val skilled = core.updateRolePoints(doctor, "pharmaceuticals", 1)
        fun recipe(key: String) = CatalogueItem(1, 1, key, data = buildJsonObject {
            put("red_key", key)
            put("red_kind", "pharmaceutical")
        })
        val selected = core.toggleStartingRecipe(skilled, recipe("a"))
        assertFailsWith<IllegalArgumentException> { core.toggleStartingRecipe(selected, recipe("b")) }
        val reduced = core.updateRolePoints(selected, "pharmaceuticals", 0)
        assertTrue(core.roleChoices(reduced)["knownRecipes"].arrayValue().isEmpty())
    }

    @Test fun backgroundLanguagesKeepPreviouslyChosenExceptions() {
        val bg = CatalogueItem(1, 11, "Образец", data = buildJsonObject {
            putJsonObject("lang_choice") { put("count", 1) }
        })
        val draft = CreationDraft(selected = mapOf("background" to bg.id))
        val meta = HandbookMetadata(suggests = mapOf("6" to listOf(Suggest(21, 6, "A"), Suggest(9999, 6, "B"))))
        val ctx = CreationContext(draft, listOf(bg), meta, profile("creation"))
        fun options(c: CreationContext) = creationChoices(c, 3).single().options.map { it.first }
        assertEquals(listOf("21"), options(ctx))
        assertEquals(listOf("21", "9999"), options(ctx.copy(draft = draft.copy(
            choices = mapOf("backgroundLanguages" to listOf("9999"))))))
    }
}
