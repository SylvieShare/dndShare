package ru.dndshare.client

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class AdvancementMatrixTest {
    @Test fun completeEveryCatalogueSelectionWithPrerequisites() {
        val matrix = WireJson.parseToJsonElement(File(System.getProperty("creation.matrix")).readText()).jsonObject
        for (edition in matrix.getValue("editions").jsonArray.map { it.jsonObject }) {
            val items = edition.getValue("items").jsonArray.map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }
                .associateBy { it.id }
            val cases = edition.getValue("abilitySets").jsonArray.map { it.jsonObject }
            val children = items.values.filter { it.typeId == 4L && it.data["selection_parent_id"].referenceId() != null }
            assertEquals(children.map { it.id }.toSet(), cases.map { it["target"].referenceId() }.toSet())
            for (case in cases) {
                val sheet = CharacterSheet("DND5",1,buildJsonObject { put("values",case.getValue("values")) },1)
                val parent = items.getValue(case.getValue("parent").jsonPrimitive.long)
                val answers = case["answers"].arrayValue().associate {
                    requireNotNull(it.referenceId()) to it.jsonObject["choices"].objectValue()
                }
                val patch = completeAbilitySet(sheet,parent,answers,items,HandbookMetadata())
                val result = sheet.copy(data = applySheetPatches(sheet.data,patch))
                val entries = result.values["abilities_class"].arrayValue()
                assertEquals(case["expected"],JsonArray(entries.map { it.jsonObject.getValue("id") }))
                val learned = selectedAbilityEntries(result,parent.id,items)
                assertEquals(answers.size,learned.map { it.jsonObject.text("uid").ifBlank { error("Missing uid") } }.distinct().size)
                for (entry in learned) {
                    assertEquals(answers[entry.referenceId()],entry.jsonObject["choices"].objectValue())
                }
                assertEquals(sheet.values["spells"].objectValue()["tabs"],result.values["spells"].objectValue()["tabs"])
            }
        }
    }

    @Test fun replayClassAndSubclassProgressions() {
        val matrix=WireJson.parseToJsonElement(File(System.getProperty("creation.matrix")).readText()).jsonObject
        val mismatches=linkedMapOf<String,MutableList<String>>()
        for (edition in matrix.getValue("editions").jsonArray.map { it.jsonObject }) {
            val items=edition.getValue("items").jsonArray.map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }
                .associateBy { it.id }
            val classes=items.values.filter { it.typeId==9L }
            val meta = HandbookMetadata(suggests = matrix.getValue("suggests").jsonObject.mapValues { (_, rows) ->
                rows.jsonArray.map { WireJson.decodeFromJsonElement<Suggest>(it) }
            })
            val training = edition.getValue("training").jsonArray.map { it.jsonObject }
            assertEquals(classes.map { it.id }, training.map { it["id"].referenceId() })
            for (record in training) {
                val id = record.getValue("id").jsonPrimitive.long
                val start = CharacterSheet("DND5",1,buildJsonObject {
                    putJsonObject("values") {
                        putJsonObject("lvl") { put("level", 1) }
                        putJsonArray("classes") { addJsonObject { put("id", classes.first { it.id != id }.id); put("level",1) } }
                    }
                },1)
                val select = buildJsonObject { put("classId",id) }
                val next = LevelAdvancement(start,select,items,testPolicy(start,items),meta)
                val actual = start.values.toMutableMap()
                advancementProficiencies(next,actual,preview=true)
                assertEquals(record["grants"],actual["proficiencies"].objectValue(),items[id]?.name)
                assertEquals(record["picks"],buildJsonObject {
                    for (choice in next.training) {
                        assertTrue(choice.complete)
                        put(choice.field,JsonArray(choice.options.map { it.id }.sorted().map(::JsonPrimitive)))
                    }
                },items[id]?.name)
            }
            val children=items.values.filter { it.typeId==4L }.groupBy { it.data["selection_parent_id"].referenceId() }
            val mixed=edition.getValue("multiclass").jsonArray
            assertEquals(3*classes.size*(classes.size-1)/2,mixed.size)
            for (case in mixed.map { it.jsonObject }) {
                val entries=case.getValue("entries").jsonArray.map { it.jsonObject }
                val pools=spellSlotPools(entries,items)
                assertEquals(case["slots"],JsonArray(pools["long_rest"].arrayValue().map { it.jsonObject.getValue("total") }),entries.toString())
                assertEquals(case["pact"],JsonArray(pools["short_rest"].arrayValue().flatMap {
                    listOf(it.jsonObject.getValue("level"),it.jsonObject.getValue("total"))
                }),entries.toString())
            }
            val rows=edition.getValue("advancement").jsonArray.map { it.jsonObject }
            assertEquals(items.values.filter { it.typeId==17L }.map { it.id }.toSet(),rows.mapNotNull { it["subclassId"].referenceId() }.toSet())
            for (cls in classes) assertEquals((1..20).toSet(),rows.filter {
                it["classId"].referenceId()==cls.id && it["subclassId"]==null
            }.map { it["level"].number() }.toSet())
            for ((level,group) in rows.groupBy { it["level"].number() }) {
                // All class options for one level can be evaluated by a single Go request.
                fun sheet(entries:JsonArray,at:Int,owned:JsonArray=JsonArray(emptyList()))=CharacterSheet("DND5",1,buildJsonObject {
                    putJsonObject("values") {
                        putJsonObject("lvl") { put("level",at) }
                        put("classes",entries)
                        put("abilities_class",owned)
                    }
                },1)
                val previous=JsonArray(classes.map { buildJsonObject { put("id",it.id);put("level",level-1) } })
                val policy=testPolicy(sheet(previous,level-1),items)
                for (row in group) {
                    val id=requireNotNull(row["classId"].referenceId())
                    val sub=row["subclassId"].referenceId()
                    val picked=row["picked"]==JsonPrimitive(true)
                    fun entry(at:Int,branch:Long?)=buildJsonObject {
                        put("id",id);put("level",at)
                        if (branch!=null) putJsonObject("subclass") { put("id",branch) }
                    }
                    val old=if (level==1) emptyList() else listOf(entry(level-1,sub?.takeUnless { picked }))
                    val input=buildJsonObject { put("classId",id);if (picked) put("subclassId",sub) }
                    val plan=LevelAdvancement(sheet(JsonArray(old),level-1),input,items,policy)
                    fun checkField(field:String,actual:JsonElement) {
                        if (row[field]!=actual) mismatches.getOrPut(field) { mutableListOf() }
                            .add(listOf(edition.text("version"),id,sub,level,picked,row[field],actual).joinToString(" / "))
                    }
                    fun ids(list:List<Long>)=JsonArray(list.distinct().sorted().map(::JsonPrimitive))
                    checkField("abilities",ids(plan.newFeatures.map { it.id }))
                    checkField("asi",JsonPrimitive(plan.hasAsi))
                    checkField("spells",ids(plan.classSpellIds(emptySet())))
                    checkField("withOptions",ids(plan.classSpellIds(row["options"].arrayValue().map { it.jsonPrimitive.content }.toSet())))
                    val slots=spellSlotPools(plan.classesAfter(),items)
                    checkField("slots",JsonArray(slots["long_rest"].arrayValue().map { it.jsonObject.getValue("total") }))
                    checkField("pact",JsonArray(slots["short_rest"].arrayValue().flatMap {
                        listOf(it.jsonObject.getValue("level"),it.jsonObject.getValue("total"))
                    }))
                    checkField("maxCircle",JsonPrimitive(plan.magic.maxCircle))
                    checkField("rules",plan.magic.rules?.let { rule -> buildJsonArray {
                        add(rule.mode);add(rule.classId?.let(::JsonPrimitive) ?: JsonNull)
                        add(rule.cantrips?.let(::JsonPrimitive) ?: JsonNull);add(rule.spells?.let(::JsonPrimitive) ?: JsonNull)
                        add(rule.levelUpChoices);add(rule.unrestricted);add(ids(rule.allowedSchools.toList()))
                    } } ?: JsonNull)
                    val owned=JsonArray(row["all"].arrayValue().map { buildJsonObject { put("id",it) } })
                    val after=sheet(JsonArray(plan.classesAfter()),level,owned)
                    val scores = listOf("STR","DEX","CON","INT","WIS","CHA").mapIndexed { index, stat ->
                        stat to buildJsonObject { putJsonObject("value") { put("base",10+index*2) } }
                    }
                    val counted = after.copy(data = buildJsonObject { put("values",JsonObject(after.values + scores)) })
                    checkField("counters",buildJsonArray {
                        for (entry in owned) {
                            val owner = items.getValue(requireNotNull(entry.referenceId()))
                            val rules = listOf(owner.data) + owner.data["use_resources"].arrayValue().map { it.jsonObject }
                            for ((index,rule) in rules.withIndex()) addJsonArray {
                                add(owner.id)
                                add(index)
                                add(resourceMaximum(rule,owner,entry.jsonObject,counted)?.let(::JsonPrimitive) ?: JsonNull)
                            }
                        }
                    })
                    val grants=syncAbilitySpellGrants(after,items,emptyList())
                    checkField("grants",JsonArray(grants.map { it.jsonObject.getValue("key") }))
                    val withGrants=after.copy(data=buildJsonObject {
                        put("values",JsonObject(after.values+("spells" to buildJsonObject { put("grants",grants) })))
                    })
                    checkField("eligible",buildJsonArray {
                        for (choice in row["choices"].arrayValue()) {
                            val parent=items.getValue(choice.jsonArray[0].jsonPrimitive.long)
                            add(buildJsonArray {
                                add(parent.id)
                                add(ids(children[parent.id].orEmpty().filter {
                                    selectedAbilityEligibility(it,parent,withGrants).isEmpty()
                                }.map { it.id }))
                            })
                        }
                    })
                    for (counts in row["choices"].arrayValue().map { it.jsonArray }) {
                        val parent=items.getValue(counts.first().jsonPrimitive.long)
                        assertEquals(counts[1].jsonPrimitive.int,abilitySelectionCount(parent,after),parent.name)
                        assertEquals(counts[2].jsonPrimitive.int,abilityReplacementCount(parent,after),parent.name)
                    }
                }
            }
        }
        assertTrue(mismatches.isEmpty(),mismatches.entries.joinToString("\n") { (key,rows) ->
            "$key ("+rows.size+"): "+rows.take(3).joinToString()
        })
    }
}
