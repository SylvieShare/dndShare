package ru.dndshare.client

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class FeatWizardMatrixTest {
    @Test fun compareFeatAssembly() {
        val matrix = WireJson.parseToJsonElement(File(System.getProperty("creation.matrix")).readText()).jsonObject
        val rules = WireJson.parseToJsonElement(File(System.getProperty("creation.profiles"), "creation.json").readText()).jsonObject
        val meta = HandbookMetadata(suggests = matrix.getValue("suggests").jsonObject.mapValues { (_, rows) ->
            rows.jsonArray.map { WireJson.decodeFromJsonElement<Suggest>(it) }
        })
        val errors = linkedMapOf<String, String>()
        for (edition in matrix.getValue("editions").jsonArray.map { it.jsonObject }) {
            val rows = edition.getValue("items").jsonArray.map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }
                .filter { it.typeId in setOf(5L,7L,9L) }
            val base = CreationContext(CreationDraft(version = edition.text("version")), rows, meta, rules)
            val cases = edition.getValue("featCases").jsonArray.map { it.jsonObject }
            assertEquals(rows.filter { it.typeId == 7L }.map { it.id }.toSet(), cases.map { it["id"].referenceId() }.toSet())
            for (case in cases) {
                val id = case.text("id")
                val choices = buildMap<String, List<String>> {
                    fun pick(field: String, key: String, prefix: String) {
                        val selection = case[field] as? JsonObject ?: return
                        put(key, listOf(id))
                        for ((name, values) in selection) put("$prefix|$name", values.jsonArray.map { it.jsonPrimitive.content })
                    }
                    pick("racePick","feats",id)
                    pick("originPick","originFeat","origin:$id")
                }
                val draft = base.draft.copy(choices = choices, method = "point",
                    scores = creationStats.associateWith { case["score"].number() },
                    selected = mapOf("charClass" to case.getValue("cls").jsonPrimitive.long))
                val ctx = base.copy(draft = draft)
                val values = assembleCharacter(ctx, stableIds = true).getValue("values").jsonObject
                val initial = ctx.testedCreation()
                val opened = CharacterSheet("DND5",1,initial,1,sourceVersion=draft.version)
                val derived = DndDerivedValues(opened,ctx.items,meta).tested()
                assertEquals(derived.hpMaximum(),opened.values["hp"].objectValue()["current"].number(),id)
                assertEquals(values["hp"].objectValue()["max"],opened.values["hp"].objectValue()["max"],id)
                val expected = case.getValue("expected").jsonObject
                val actual = capture(values)
                assertEquals(expected.keys, actual.keys)
                for ((key, value) in actual) if (value != expected[key]) {
                    val label = draft.version + " " + base.items[id.toLong()]?.name + " " + key
                    errors[label] = "$label $value vs " + expected[key]
                }
            }
        }
        assertTrue(errors.isEmpty(), errors.values.joinToString("\n"))
    }

    private fun capture(values: JsonObject): JsonObject = buildJsonObject {
        val entries = values["abilities_feats"].arrayValue().map { it.jsonObject }
        val owners = entries.map { "feat:" + it.text("uid").ifBlank { it.text("id") } }
        assertEquals(owners.size,owners.distinct().size)
        putJsonArray("effects") {
            for (stat in creationStats) addJsonArray {
                for (bonus in values[stat].objectValue()["value"].objectValue()["bonuses"].arrayValue()) addJsonArray {
                    add(bonus.jsonObject["value"].number())
                    add(owners.indexOf(bonus.jsonObject.text("sourceFeatKey")))
                }
            }
        }
        put("hp", values["hp"].objectValue()["current"].number())
        putJsonArray("feats") {
            for (row in entries) addJsonArray {
                add(row.getValue("id")); add(row.getValue("count")); add(row.text("uid").isNotEmpty())
                add(row["resource_version"] ?: JsonNull); add(row["choices"].objectValue())
            }
        }
        putJsonArray("saves") { for (stat in creationStats) if (values[stat].objectValue()["save_up"] == JsonPrimitive(true)) add(stat) }
        putJsonObject("skills") {
            for (stat in creationStats) for ((key, skill) in values[stat].objectValue()["skills"].objectValue()) {
                val rank = skill.objectValue()["up"].number()
                if (rank > 0) put(key, rank)
            }
        }
        put("proficiencies", JsonObject(values["proficiencies"].objectValue().filterValues { it.arrayValue().isNotEmpty() }
            .mapValues { (_, labels) -> JsonArray(labels.arrayValue().distinct().sortedBy { it.jsonPrimitive.content }) }))
        put("grants", JsonArray(values["spells"].objectValue()["grants"].arrayValue().map { raw ->
            val source = raw.jsonObject["source"].objectValue()
            val owner = source.text("entry_key").ifBlank { source.text("item_id") }
            buildJsonArray {
                add(owners.indexOf("feat:$owner"))
                add(raw.jsonObject.getValue("id")); add(source.getValue("kind")); add(source.getValue("item_id"))
                add(raw.jsonObject["casting_ability"] ?: JsonNull); add(raw.jsonObject["cast_level"] ?: JsonNull)
                add(raw.jsonObject["slotless"] == JsonPrimitive(true))
                add(raw.jsonObject["counts_as_known"] == JsonPrimitive(true))
            }
        }.sortedBy { row -> row.joinToString(",") { it.jsonPrimitive.contentOrNull.orEmpty() } }))
    }
}
