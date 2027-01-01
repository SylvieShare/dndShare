package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class CreationDocumentTest {
    private fun item(id: Long, type: Long, json: String) = CatalogueItem(
        id, type, "Запись $id", data = WireJson.parseToJsonElement(json).jsonObject
    )
    private val job = item(1, 9, """{"spellcasting":{"ability":5},"granted_spells":[
        {"spell":50,"option":"lake"},{"spell":51,"option":"fire"},{"spell":50,"option":"lake"},
        {"spell":52,"level":2},{"spell":{"id":53}}]}""")
    private val ability = item(2, 4, """{"class_ids":[1],"choices":[
        {"key":"land","options":[{"value":"lake"},{"value":"fire"}]},
        {"key":"tongue","from_suggest_id":6}]}""")
    private val draft = CreationDraft(selected = mapOf("charClass" to 1L), choices = mapOf(
        "2|land" to listOf("lake"), "2|tongue" to listOf("22"), "999|other" to listOf("fire")
    ))
    private fun context(items: List<CatalogueItem>, data: CreationDraft = draft) =
        CreationContext(data, items, HandbookMetadata(), JsonObject(emptyMap()))

    @Test fun vampireCreationRequiresOnlyNameAndKeepsPortraitSeparateFromIcon() {
        val blank = CreationDraft(template = "VTM20", version = "V20", editionId = 3, name = "  ")
        fun build(draft: CreationDraft) = context(emptyList(), draft)
        assertEquals(listOf("Введите имя персонажа."), creationErrors(build(blank), 5))
        val named = blank.copy(name = " Мира ")
        assertTrue(creationErrors(build(named), 5).isEmpty())
        fun values(draft: CreationDraft) = assembleCharacter(build(draft)).getValue("values").jsonObject
        assertEquals(buildJsonObject { put("char_name", "Мира") }, values(named))
        val face = buildJsonObject { put("upload_id", 91); put("url", "/api/storage/images/91") }
        val fields = listOf("clan", "mask", "sire", "nature", "persona", "clan_weakness", "notes")
        val extended = named.copy(portraitUpload = face, iconUploadId = 92,
            persona = fields.associateWith { " $it " } + mapOf("char_name" to "Замена", "ava" to "Замена", "hp" to "5"))
        val expected = buildJsonObject {
            put("char_name", "Мира")
            put("ava", face)
            for (field in fields) put(field, field)
        }
        assertEquals(expected, values(extended))
        assertEquals(values(named), values(named.copy(persona = mapOf("notes" to "   "))))
    }

    @Test fun newCharacterStartsAtProjectedMaximumWithoutPersistingTheSameBonusTwice() {
        val hero = draft.copy(selected=mapOf("race" to 10L,"charClass" to 11L),choices=emptyMap())
        val ctx=context(listOf(
            item(10,8,"{}"), item(11,9,"""{"hit_die":"d10"}"""),
            item(12,3,"""{"race_ids":[10],"hp_bonuses":[{"per_level":1},{"level":2,"base":50}]}"""),
            item(13,4,"""{"class_ids":[11],"hp_bonuses":[{"base":2}]}"""),
        ),hero)
        val data=ctx.testedCreation()
        val sheet=CharacterSheet("DND5",1,data,1)
        val health=sheet.values["hp"].objectValue()
        assertEquals(10,sheet.hpMaximum())
        assertEquals(10,health["history"].arrayValue().single().objectValue()["gain"].number())
        assertEquals(13,health["current"].number())
        val hit=assertNotNull(sheet.healthChange(HealthOperation.Damage,4,13))
        val wounded=JsonObject(health + ("current" to JsonPrimitive(hit.current)))
        val reopened=sheet.copy(data=JsonObject(data+("values" to JsonObject(sheet.values+("hp" to wounded)))))
        assertEquals(13,DndDerivedValues(reopened,ctx.items).tested().hpMaximum())
        assertEquals(9,reopened.values["hp"].objectValue()["current"].number())
    }

    @Test fun featureChoicesPersistWithTheirOwnerAndGateOnlyTheChosenSpells() {
        val ctx = context(listOf(job, ability))
        val values = creationEvaluation(ctx).values
        val index = values["feature_choices"].objectValue()
        assertEquals(setOf("2:land", "2:tongue"), index.keys)
        assertEquals(JsonPrimitive(22), index["2:tongue"].arrayValue().single())
        assertEquals(index["2:land"], values["abilities_class"].arrayValue().single()
            .objectValue()["choices"].objectValue()["land"])
        val book = values["spells"].objectValue()
        assertEquals(listOf(50L, 53L), book["grants"].arrayValue().map { it.referenceId() })
        assertEquals(listOf(50L, 52L, 53L), job.data.grantedSpellIds(2, values.featureChoiceLabels()))
        val other = ctx.copy(draft = pickCreationChoice(ctx,"2|land","fire",1))
        assertEquals(listOf(51L, 53L), creationEvaluation(other).values["spells"].objectValue()["grants"]
            .arrayValue().map { it.referenceId() })
    }

    @Test fun levelUpRetainsTheOriginalChoiceAndAppliesNewConditionalGrantsOnce() {
        val later = item(3, 4, """{"class_ids":[1],"level":2,"choices":[
            {"key":"option","options":[{"value":"fire","label":"Огонь"}]}]}""")
        val ctx = context(listOf(job, ability, later))
        val sheet = creationEvaluation(ctx)
        val input = WireJson.parseToJsonElement("""{"classId":1,"choices":{"3":{"option":["fire"]}}}""").jsonObject
        val plan = LevelAdvancement(sheet, input, ctx.items, testPolicy(sheet, ctx.items))
        val result = applySheetPatches(sheet.data, levelAdvancementPatches(plan))["values"].objectValue()
        assertEquals(setOf("2:land", "2:tongue", "3"), result["feature_choices"].objectValue().keys)
        val granted = result["spells"].objectValue()["grants"].arrayValue().mapNotNull { it.referenceId() }
        assertEquals(listOf(50L, 51L, 52L, 53L), granted.sorted())
    }

    @Test fun onlyTheMatchingSkillGrantIsHandledByADerivedEffect() {
        val skills = item(2, 4, """{"class_ids":[1],"choices":[
            {"key":"trained","from_suggest_id":15},
            {"key":"expert","from_suggest_id":15,"requires_proficiency":true,"exclude_rank":2}],
            "derived_effects":[{"kind":"skill_proficiency","choice_key":"trained"}]}""")
        val ctx = context(listOf(job,skills), draft.copy(choices=mapOf("2|expert" to listOf("1"),"2|trained" to listOf("2"))))
        val values = creationEvaluation(ctx).values
        assertEquals(2, values["STR"].objectValue()["skills"].objectValue()["1"].objectValue()["up"].number())
        assertNull(values["DEX"].objectValue()["skills"].objectValue()["2"])
    }

    @Test fun backgroundKeepsOriginalToolUntilAValidReplacementAndPreservesPersonalNotes() {
        val bg = item(3, 11, """{"tool_prof":[7],"feature_desc":"<p>Пример <b>текста</b>.</p>",
            "item_choices":[{"grants_tool_proficiency":true,"key":"music","replace_tool_prof_id":7,"option_item_ids":[4]}]}""")
        val ctx = context(listOf(bg,item(4,14,"{}"),item(5,14,"{}")),
            CreationDraft(selected=mapOf("background" to 3L),persona=mapOf("notes" to "<p>Моя запись</p>")))
            .copy(metadata = HandbookMetadata(suggests=mapOf("5" to listOf(Suggest(7,5,"Инструменты")))))
        fun tools(c: CreationContext) = creationEvaluation(c).values["proficiencies"].objectValue()["Инструменты"]
            .arrayValue().single().jsonPrimitive.content
        assertEquals("Инструменты", tools(ctx))
        assertEquals("Инструменты", tools(ctx.copy(draft=pickCreationChoice(ctx,"background:music","5",1))))
        assertEquals("Запись 4", tools(ctx.copy(draft=pickCreationChoice(ctx,"background:music","4",1))))
        assertEquals("Умение предыстории — Пример текста.\n\n<p>Моя запись</p>",creationEvaluation(ctx).values.text("notes"))
    }
}
