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

    @Test fun variantBonusesAreAppliedOnlyToTheSelectedOrigin() {
        val race = entry(1,8,"Вид","""{"speed":25,"variants":[{"value":"a","speed":35,"asi":[{"ability":2,"bonus":2}]}]}""")
        val hidden = entry(2,3,"Техническая запись","""{"race_ids":[1],"choice_only":true}""")
        val draft = CreationDraft(selected = mapOf("race" to 1L),raceVariant = "a")
        val ctx = CreationContext(draft,listOf(race,hidden),HandbookMetadata(),json("{}"))
        assertEquals(listOf("25 фт."),ctx.summaryFor(race).badges)
        assertEquals(listOf("35 фт.","DEX +2"),ctx.summaryFor(race,true).badges)
        assertEquals(listOf(hidden),ctx.features(true))
        assertTrue(ctx.summaryFor(race).abilities.isEmpty())
        assertFalse("DEX +2" in ctx.copy(draft = draft.copy(version = "2024")).summaryFor(race,true).badges)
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
