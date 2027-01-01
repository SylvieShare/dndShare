package ru.dndshare.client

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class CreationSummaryTest {
    private fun json(raw: String) = WireJson.parseToJsonElement(raw).jsonObject
    private fun entry(id: Long, type: Long, title: String, data: String = "{}") =
        CatalogueItem(id, type, title, data = json(data))

    @Test fun unselectedOriginShowsAvailableSizesWithoutLeakingTheCurrentVariant() {
        val race=entry(1,8,"Вид","""{"size":"Средний","variants":[{"value":"s","size":"Маленький"},{"value":"m","size":"Средний"}]}""")
        val draft=CreationDraft(version="2024",selected=mapOf("race" to 1L),raceVariant="s")
        val ctx=CreationContext(draft,listOf(race),HandbookMetadata(),json("{}"))
        assertEquals(listOf("Маленький / Средний"),ctx.summaryFor(race).badges)
        assertEquals(listOf("Маленький"),ctx.summaryFor(race,true).badges)
        val same=entry(2,8,"Другой","""{"variants":[{"size":"Средний"},{"size":"Средний"}]}""")
        assertEquals(listOf("Средний"),ctx.summaryFor(same).badges)
    }

    @Test fun previewUsesOnlyTheCandidatesOwnFirstLevelFeatures() {
        val bard = entry(1,9,"Бард","""{"saves":[2,6],"armor_prof":[5],"subclass_level":1}""")
        val branch = entry(2,17,"Коллегия","""{"class":1,"granted_spells":[{"spell":10,"level":1},{"spell":11,"level":2}]}""")
        val base = entry(3,4,"Вдохновение","""{"class_ids":[1]}""")
        val bonus = entry(4,4,"Муза","""{"class_ids":[1],"subclass_ids":[2]}""")
        val future = entry(5,4,"Потом","""{"class_ids":[1],"level":2}""")
        val other = entry(6,9,"Другой класс")
        val spell = entry(10,5,"Свет")
        val draft = CreationDraft(selected = mapOf("charClass" to 1L, "subclass" to 2L))
        val meta = HandbookMetadata(suggests = mapOf("3" to listOf(Suggest(5,3,"Лёгкие"))))
        val ctx = CreationContext(draft, listOf(bard,branch,base,bonus,future,other,spell),meta,json("{}"))
        val card = ctx.summaryFor(bard)
        assertEquals(listOf(base),card.abilities)
        assertEquals(listOf(bonus),ctx.summaryFor(branch).abilities)
        assertEquals(ctx.features(false), ctx.summaryFor(bard, true).abilities)
        assertTrue(ctx.summaryFor(other).abilities.isEmpty())
        assertEquals("Ловкость, Харизма",card.facts.toMap()["Спасброски"])
        assertEquals("Лёгкие",card.facts.toMap()["Доспехи"])
        assertEquals("Свет",ctx.summaryFor(branch).facts.toMap()["Дарованные заклинания"])
    }

    @Test fun showLaterBranchesWithoutOfferingAnEarlyChoice() {
        val early = entry(1,9,"Жрец","""{"subclass_level":1,"subclasses":[{"id":2}]}""")
        val later = early.copy(data=json("""{"subclass_level":3,"subclasses":[2]}"""))
        val branch = entry(2,17,"Домен","""{"class":{"id":1}}""")
        val draft = CreationDraft(version="2024",selected=mapOf("charClass" to 1L))
        val ctx = CreationContext(draft,listOf(later,branch),HandbookMetadata(),json("{}"))
        val summary = ctx.summaryFor(later,true)
        assertEquals("Домен",summary.facts.toMap()["Архетипы · ур. 3"])
        assertFalse("Архетип" in summary.choices)
        assertTrue("Архетип" in ctx.summaryFor(early,true).choices)
        assertFalse(ctx.summaryFor(early,true).facts.any { it.first.startsWith("Архетипы") })
    }

    @Test fun variantBonusesAreAppliedOnlyToTheSelectedOrigin() {
        val race = entry(1,8,"Вид","""{"speed":25,"variants":[{"value":"a","speed":35,"asi":[{"ability":2,"bonus":2}]}]}""")
        val hidden = entry(2,3,"Техническая запись","""{"race_ids":[1],"choice_only":true}""")
        val draft = CreationDraft(selected = mapOf("race" to 1L),raceVariant = "a")
        val ctx = CreationContext(draft,listOf(race,hidden),HandbookMetadata(),json("{}"))
        assertEquals(listOf("25 фт.","Характеристики зависят от варианта"),ctx.summaryFor(race).badges)
        assertEquals(listOf("35 фт.","ЛОВ +2"),ctx.summaryFor(race,true).badges)
        assertEquals(listOf(hidden),ctx.features(true))
        assertTrue(ctx.summaryFor(race).abilities.isEmpty())
        assertFalse("ЛОВ +2" in ctx.copy(draft = draft.copy(version = "2024")).summaryFor(race,true).badges)
    }

    @Test fun changingVariantSourceCannotApplyTheOldDefenseEvenWithTheSameKey() {
        val parent=entry(1,8,"Вид","""{"subraces":[2,3,4],"variants":[{"value":"same","speed":25},{"value":"parent"}]}""")
        val branch=entry(2,16,"Север","""{"variants":[{"value":"same","speed":40,"defenses":[
            {"kind":"resistance","damage_type":"5"},{"kind":"other","damage_type":4},{"kind":"immunity","damage_type":0}]}]}""")
        val ctx=CreationContext(CreationDraft(selected=mapOf("race" to 1L),raceVariant="same"),
            listOf(parent,branch,entry(3,16,"Юг"),entry(4,16,"Запад")),HandbookMetadata(),json("{}"))
        val north=ctx.copy(draft=chooseCreationItem(ctx,"subrace",2))
        assertEquals("",north.draft.raceVariant)
        assertEquals(1,north.variants.size)
        val stale=north.copy(draft=north.draft.copy(raceVariant="parent"))
        assertContains(creationErrors(stale,1),"Выберите вариант происхождения.")
        assertFalse("race_variant" in assembleCharacter(stale)["values"]!!.jsonObject)
        val chosen=north.copy(draft=chooseCreationVariant(north,"same"))
        val values=assembleCharacter(chosen)["values"]!!.jsonObject
        assertEquals(JsonPrimitive(40),values["speed"]!!.jsonObject["base"])
        assertEquals(json("""{"kind":"resistance","damage_type":5}"""),values["defenses"]!!.jsonArray.single())
        assertEquals("",chooseCreationItem(chosen,"subrace",3).raceVariant)
        val filtered=chosen.copy(
            draft=chosen.draft.copy(contentSources=json("""{"mode":"selected","ids":[18]}""")),
            allItems=chosen.allItems.map { if(it.id==2L) it.copy(contentSources=listOf(Book(19,"Другая книга"))) else it },
        ).refreshSelections()
        assertNull(filtered.draft.selected["subrace"])
        assertEquals("",filtered.draft.raceVariant)
        assertContains(filtered.removed,"Вариант происхождения")
        val inherited=ctx.copy(draft=chooseCreationItem(ctx,"subrace",3))
        assertEquals("same",chooseCreationItem(inherited,"subrace",4).raceVariant)
    }

    @Test fun heritagePreviewListsFutureSpellsWithoutGrantingThemEarlyOrLeakingSiblings() {
        val rows=listOf(
            entry(1,8,"Вид","""{"subraces":[2,3]}"""),entry(2,16,"Север"),entry(3,16,"Юг"),
            entry(10,3,"Скрытая магия","""{"race_ids":[1],"subrace_ids":[2],"choice_only":true,
                "granted_spells":[{"spell":52,"level":5},{"spell":{"id":51},"level":1,"ability":6},{"spell":52,"level":3}]}"""),
            entry(11,3,"Соседняя ветка","""{"race_ids":[1],"subrace_ids":[3],"granted_spells":[{"spell":53}]}"""),
            entry(12,3,"Поздняя магия","""{"race_ids":[1],"level":7,"granted_spells":[{"spell":54},{"spell":55}]}"""),
            entry(51,5,"Свет"),entry(52,5,"Тьма"),entry(53,5,"Огонь"),entry(54,5,"Звезда"),entry(55,5,"Скрыто").copy(hidden=true))
        val ctx=CreationContext(CreationDraft(selected=mapOf("race" to 1L,"subrace" to 2L)),rows,HandbookMetadata(),json("{}"))
        assertEquals(listOf(51L to 1,52L to 3,54L to 7),ctx.originSpellLevels().toList())
        val values=assembleCharacter(ctx)["values"]!!.jsonObject
        val grant=values["spells"]!!.jsonObject["grants"]!!.jsonArray.single().jsonObject
        assertEquals(JsonPrimitive(51),grant["id"])
        assertEquals(JsonPrimitive(6),grant["casting_ability"])
        val caster=ctx.copy(draft=ctx.draft.copy(selected=ctx.draft.selected+("charClass" to 4L)),
            allItems=rows+entry(4,9,"Класс","""{"granted_spells":[{"spell":53,"level":1}]}"""))
        assertEquals(listOf(53L),caster.classSpellPreview().map { it.id })
        val other=ctx.copy(draft=chooseCreationItem(ctx,"subrace",3))
        assertEquals(listOf(53L,54L),other.originSpellLevels().keys.toList())
    }

    @Test fun appearanceUsesTheMostSpecificExportedHintAndFallsBackToParent() {
        val profiles = File(System.getProperty("creation.profiles"))
        val rules = json(File(profiles,"creation.json").readText())
        val half = entry(1,8,"Полуэльф")
        val sub = entry(2,16,"Северный")
        val ctx = CreationContext(CreationDraft(selected = mapOf("race" to 1L,"subrace" to 2L)),
            listOf(half,sub),HandbookMetadata(),rules)
        assertContains(ctx.appearanceHints().text("age"), "180")
        assertTrue(ctx.copy(allItems = listOf(half.copy(name="Новый вид"))).appearanceHints().isEmpty())
    }

    @Test fun backgroundUsesEditionMetadata() {
        val bg = entry(1,11,"Артист","""{"skills":[2],"ability_options":[1,2,6],"origin_feat_id":3}""")
        val meta = HandbookMetadata(suggests = mapOf("15" to listOf(Suggest(2,15,"Акробатика"))))
        val ctx = CreationContext(CreationDraft(version="2024"),listOf(bg,entry(3,7,"Черта артиста")),meta,json("{}"))
        val card = ctx.summaryFor(bg)
        assertContains(card.badges,"Акробатика")
        assertEquals("Черта артиста",card.facts.toMap()["Черта"])
        assertEquals("Сила, Ловкость, Харизма",card.facts.toMap()["Характеристики"])
    }
}
