package ru.dndshare.client

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class InventoryWizardMatrixTest {
    private fun compact(rows: List<JsonElement>) = buildJsonArray {
        for (row in rows.map { it.jsonObject }) addJsonArray {
            add(row["item_id"] ?: JsonNull)
            add(row["count"].number(1))
            add(row["params"].objectValue())
        }
    }

    @Test fun backgroundGrantsAndFinalInventoryMatchVue() {
        val matrix = WireJson.parseToJsonElement(File(System.getProperty("creation.matrix")).readText()).jsonObject
        val rules = WireJson.parseToJsonElement(File(System.getProperty("creation.profiles"), "creation.json").readText()).jsonObject
        val meta = HandbookMetadata(suggests = matrix.getValue("suggests").jsonObject.mapValues { (_, rows) ->
            rows.jsonArray.map { WireJson.decodeFromJsonElement<Suggest>(it) }
        })
        val errors = linkedSetOf<String>()
        for (edition in matrix.getValue("editions").jsonArray.map { it.jsonObject }) {
            val rows = edition.getValue("items").jsonArray.map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }
            val base = CreationContext(CreationDraft(version = edition.text("version")), rows, meta, rules)
            val cases = edition.getValue("possessions").jsonArray.map { it.jsonObject }
            assertEquals(rows.filter { it.typeId == 11L }.map { it.id }.toSet(), cases.map { it["origin"].referenceId() }.toSet())
            for (case in cases) {
                val choices = case["selected"].objectValue().entries.associate { (key, value) ->
                    "background:$key" to listOf(value.jsonPrimitive.content)
                }.toMutableMap()
                if (case["takeGold"] == JsonPrimitive(true)) choices["backgroundGold"] = listOf("yes")
                val draft = base.draft.copy(choices = choices, equipmentChoices = case["kit"].objectValue(),
                    selected = mapOf("race" to rows.first { it.typeId == 8L }.id, "charClass" to case.getValue("cls").jsonPrimitive.long,
                        "background" to case.getValue("origin").jsonPrimitive.long))
                val ctx = base.copy(draft = draft)
                val values = assembleCharacter(ctx).getValue("values").jsonObject
                val inventory = values["items"].objectValue()
                val amounts = values["money"].objectValue()["amounts"].objectValue()
                val actual = buildJsonObject {
                    put("tools", compact(ctx.backgroundGrants.tools))
                    put("gear", compact(ctx.backgroundGrants.equipment))
                    val tools = values["proficiencies"].objectValue()["Инструменты"].arrayValue()
                    put("proficient", JsonArray(tools.sortedBy { it.jsonPrimitive.content }))
                    put("weapons", compact(values["weapon"].arrayValue()))
                    put("worn", compact(inventory["equipped"].arrayValue()))
                    put("bag", compact(inventory["sections"].arrayValue().flatMap { it.jsonObject["items"].arrayValue() }))
                    putJsonArray("coins") { for (id in 1..5) add(amounts[id.toString()].number()) }
                }
                val expected = case.getValue("expected").jsonObject
                assertEquals(expected.keys, actual.keys)
                for ((key, value) in actual) if (value != expected[key]) {
                    errors.add(draft.version + " " + ctx.item("background")?.name + " $key $value vs " + expected[key])
                }
            }
        }
        assertTrue(errors.isEmpty(), errors.take(8).joinToString("\n"))
    }
}
