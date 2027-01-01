package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import org.junit.Test
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class CreationValidationTest {
    private fun obj(value: String) = WireJson.parseToJsonElement(value).jsonObject

    private val race =
        CatalogueItem(81, 8, "Человек", data = obj("""{"feat_choice":{"count":1}}"""))
    private val fighter = CatalogueItem(91, 9, "Воин", "Fighter", obj("""{"hit_die":"d10"}"""))
    private val feat =
        CatalogueItem(
            77,
            7,
            "Требовательная черта",
            data =
                obj("""{"prereq":{"min_stats":[{"ability":1,"value":20}],"spellcasting":true}}"""),
        )

    private fun context(draft: CreationDraft, items: List<CatalogueItem>) =
        CreationContext(draft, items, HandbookMetadata(), JsonObject(emptyMap()))

    @Test
    fun aFighterCannotSatisfySpellcastingWithAnInventedEmptyBook() {
        val draft =
            CreationDraft(
                method = "point",
                scores = creationStats.associateWith { 8 },
                selected = mapOf("race" to 81, "charClass" to 91),
                choices = mapOf("feats" to listOf("77")),
            )
        val context = context(draft, listOf(race, fighter, feat))
        assertNull(creationEvaluation(context).values["spells"])
        val errors = creationErrors(context, 4)
        assertTrue(errors.any { it.contains("Способность накладывать") })
        assertTrue(errors.any { it.contains("Сила 20") })
    }

    @Test
    fun skillPreviewUsesTheDraftScoresAndDoesNotStackDuplicateProficiencies() {
        val trained = race.copy(data = obj("""{"skill_prof":[1]}"""))
        val draft = CreationDraft(selected = mapOf("race" to race.id), method = "point",
            scores = mapOf("STR" to 14), choices = mapOf("classSkills" to listOf("1")))
        val meta = HandbookMetadata(suggests = mapOf("15" to listOf(Suggest(1, 15, "Атлетика"))))
        val ctx = context(draft, listOf(trained)).copy(metadata = meta)
        val base=SkillPreview("STR",1,4,2,2,listOf(SkillGrant("Человек",1),SkillGrant("Навыки класса",1)))
        assertEquals(base,ctx.skillPreviews()[1L])
        assertEquals(2,base.breakdown().single().second)
        val changed = ctx.copy(draft = draft.copy(scores = mapOf("STR" to 8)))
        assertEquals(base.copy(modifier=1,abilityBonus=-1),changed.skillPreviews()[1L])
    }

    @Test fun expertiseTracksEverySourceAndNeverQualifiesItself() {
        val feature=CatalogueItem(98,4,"Компетентность",data=obj("""{"class_ids":[91],"choices":[{
          "key":"focus","source":"suggest_union","count":2,"requires_proficiency":true,"exclude_rank":2,
          "suggest_sources":[{"suggest_id":15,"prefix":"skill"},{"suggest_id":5,"prefix":"tool"}]}],
          "derived_effects":[{"kind":"skill_proficiency","rank":2,"choice_key":"focus",
          "target_from_choice":true,"choice_value_prefix":"skill"},{"kind":"tool_proficiency",
          "rank":2,"choice_key":"focus","target_from_choice":true,"choice_value_prefix":"tool"}]}"""))
        val meta=HandbookMetadata(suggests=mapOf("15" to listOf(Suggest(1,15,"Атлетика"),Suggest(2,15,"Акробатика")),
            "5" to listOf(Suggest(1,5,"Лютня"),Suggest(2,5,"Флейта"))))
        val bg=CatalogueItem(92,11,"Спортсмен",data=obj("""{"skills":[1]}"""))
        val owner=fighter.copy(data=obj("""{"skill_choice":{"count":1},"tool_prof_choice":{"count":1}}"""))
        val draft=CreationDraft(selected=mapOf("charClass" to 91L,"background" to 92L),
            choices=mapOf("classSkills" to listOf("1"),"classTools" to listOf("1"),
                "98|focus" to listOf("tool:1","skill:1")))
        val ctx=context(draft,listOf(owner,feature,bg)).copy(metadata=meta)
        val choice=creationChoices(ctx,2).single { it.key=="98|focus" }
        assertEquals(setOf("tool:1","skill:1"),choice.options.map { it.first }.toSet())
        assertNull(choice.issue(ctx))
        assertEquals(2,ctx.skillPreviews().getValue(1).rank)
        val preview=ctx.skillPreviews().getValue(1)
        assertEquals(4,preview.trainingBonus)
        assertEquals(listOf("Владение · Спортсмен · Воин" to 2,"Компетентность" to 2),preview.breakdown())
        assertEquals(preview.modifier,preview.abilityBonus+preview.breakdown().sumOf { it.second })
        assertEquals(listOf(SkillGrant("Спортсмен",1),SkillGrant("Воин",1),SkillGrant("Компетентность",2)),preview.grants)
        assertEquals(2,characterChoiceRank("tool:1",creationEvaluation(ctx),ctx.items,meta))
        val noClass=ctx.reconcileTraining(pickCreationChoice(ctx,"classSkills","1",1))
        assertTrue(noClass.removed.isEmpty())
        val trained=ctx.copy(draft=noClass.draft)
        val noBackground=trained.reconcileTraining(noClass.draft.copy(selected=draft.selected-"background"))
        assertEquals(listOf("tool:1"),noBackground.draft.choices["98|focus"])
        assertEquals(listOf("Компетентность · Атлетика"),noBackground.removed)
        val noTool=ctx.reconcileTraining(pickCreationChoice(ctx,"classTools","1",1))
        assertEquals(listOf("skill:1"),noTool.draft.choices["98|focus"])
        assertEquals(noTool.draft,ctx.copy(draft=noTool.draft).refreshSelections().draft)
        val offline=ctx.copy(metadata=HandbookMetadata())
        assertEquals(draft.choices["98|focus"],offline.reconcileTraining(pickCreationChoice(offline,"classTools","1",1)).draft.choices["98|focus"])
    }

    @Test fun simpleDictionaryExpertiseUsesTheUnderlyingRankBeforeWritingTheStat() {
        val feature=CatalogueItem(98,4,"Компетентность",data=obj("""{"class_ids":[91],"choice":{
          "key":"focus","from_suggest_id":15,"requires_proficiency":true,"exclude_rank":2}}"""))
        val meta=HandbookMetadata(suggests=mapOf("15" to listOf(Suggest(1,15,"Атлетика"),Suggest(2,15,"Акробатика"))))
        val draft=CreationDraft(selected=mapOf("charClass" to 91L),choices=mapOf("98|focus" to listOf("1"),"classSkills" to listOf("1")))
        val ctx=context(draft,listOf(fighter,feature)).copy(metadata=meta)
        val offer=creationChoices(ctx,2).single { it.key=="98|focus" }
        assertEquals(listOf("1" to "Атлетика"),offer.options)
        assertNull(offer.issue(ctx))
        assertEquals(2,ctx.skillPreviews().getValue(1).rank)
        val lost=ctx.reconcileTraining(pickCreationChoice(ctx,"classSkills","1",1))
        assertTrue(lost.draft.choices["98|focus"].isNullOrEmpty())
    }

    @Test
    fun earlyFeatChoicesExplainDeferredChecksAndRejectImpossibleLevels() {
        val high = CatalogueItem(78, 7, "Поздняя", data = obj("""{"prereq":{"min_level":4}}"""))
        val ctx = context(CreationDraft(selected = mapOf("race" to race.id)), listOf(race, high, feat))
        val choices = creationChoices(ctx, 1).single()
        assertTrue(choices.itemOptions)
        assertTrue("77" !in choices.invalidOptions)
        assertContains(choices.pendingRequirements.getValue("77"), "Сила 20")
        assertContains(choices.invalidOptions.getValue("78"), "4 уровень")
        val invalid = ctx.copy(draft = pickCreationChoice(ctx, "feats", "78", 1))
        assertTrue(creationErrors(invalid, 1).any { it.contains("4 уровень") })
    }

    @Test
    fun repeatingAnOriginFeatRequiresRepeatableMetadata() {
        val draft = CreationDraft(version = "2024", selected = mapOf("race" to race.id),
            choices = mapOf("originFeat" to listOf("77")))
        fun choices(repeatable: Boolean) = creationChoices(context(draft,
            listOf(race, feat.copy(data = obj("""{"category":"origin","repeatable":$repeatable}""")))), 1).single()
        assertTrue("77" in choices(false).invalidOptions)
        assertTrue("77" !in choices(true).invalidOptions)
    }

    @Test fun delayedSubclassKeepsClassMagicAndSchoolLimitsMatchTheSheet() {
        val caster=fighter.copy(data=obj("""{"caster_progression":"full","spellcasting":{
            "ability":{"id":4},"selection_mode":"spellbook","list_class":{"id":90},
            "known_progression":[{"level":1,"cantrips":1,"spells":2},{"level":3,"spells":5}],
            "allowed_schools":[1],"unrestricted_progression":[{"level":1,"count":1}]}}"""))
        val branch=CatalogueItem(92,17,"Архетип",data=obj("""{"spellcasting":{"start_level":3,"ability":5}}"""))
        fun spell(id:Long,level:Int,school:Int,source:Int=90)=CatalogueItem(id,5,"Магия $id",
            data=obj("""{"classes":[{"id":$source}],"lvl":$level,"schoolId":$school}"""))
        val rows=listOf(caster,branch,spell(11,0,2),spell(12,1,1),spell(13,1,2),spell(14,1,3),spell(15,1,1,91))
        val draft=CreationDraft(selected=mapOf("charClass" to 91L,"subclass" to 92L),
            choices=mapOf("cantrips" to listOf("11"),"spells1" to listOf("12","13")))
        val ctx=context(draft,rows)
        val choice=creationChoices(ctx,2).single { it.key=="spells1" }
        assertEquals(2,choice.count)
        assertEquals(listOf("12","13","14"),choice.options.map { it.first })
        assertEquals(setOf("14"),choice.invalidOptions.keys)
        assertTrue(creationErrors(ctx,2).isEmpty())
        val invalid=ctx.copy(draft=draft.copy(choices=draft.choices+("spells1" to listOf("13","14"))))
        assertTrue(creationErrors(invalid,2).any { it.contains("вне основных школ") })
        for(version in listOf("2014","2024")){
            val sheet=creationEvaluation(ctx.copy(draft=draft.copy(version=version)))
            val tab=sheet.values["spells"].objectValue()["tabs"].arrayValue().single().jsonObject
            assertEquals("spellbook",tab.text("mode"))
            assertEquals(4,tab["casting_ability"].number())
            val entries=tab["spells"].arrayValue().map { it.jsonObject }
            assertEquals(listOf(11L,12L,13L),entries.map { it.referenceId() })
            assertEquals(listOf(false,version=="2014",version=="2014"),entries.map { it.getValue("prepared").jsonPrimitive.boolean })
            assertContains(spellBookEligibility(sheet,tab,rows[5],ctx.items),choice.invalidOptions.getValue("14"))
            assertEquals(ctx.startingMagic?.rules,spellBookRules(sheet,tab,ctx.items)?.casting)
        }
    }

    @Test fun grantOnlyClassHasATabWithoutInventingFreeSelections() {
        val owner=fighter.copy(data=obj("""{"granted_spells":[{"spell":11,"level":1},{"spell":12,"level":3}]}"""))
        val ctx=context(CreationDraft(selected=mapOf("charClass" to 91L),choices=mapOf("spells1" to listOf("12"))),
            listOf(owner,CatalogueItem(11,5,"Свет"),CatalogueItem(12,5,"Тьма")))
        val book=creationEvaluation(ctx).values["spells"].objectValue()
        val tab=book["tabs"].arrayValue().single().jsonObject
        assertTrue(tab["spells"].arrayValue().isEmpty())
        val grant=book["grants"].arrayValue().single().jsonObject
        assertEquals(11L,grant.referenceId())
        assertEquals(tab.text("key"),grant.text("tab_key"))
    }

    @Test
    fun classChoicesCanRequireASpellSelectedOnThatSameWizardStep() {
        val caster =
            fighter.copy(
                data =
                    obj(
                        """{"hit_die":"d10","caster_progression":"full","spellcasting":{"ability":4,"start_level":1,"list_class":91,"cantrips_known":1}}"""
                    )
            )
        val parent =
            CatalogueItem(
                10,
                4,
                "Набор",
                data =
                    obj(
                        """{"class_ids":[91],"ability_selection":{"counts":[{"level":1,"count":1}]}}"""
                    ),
            )
        val child =
            CatalogueItem(
                12,
                4,
                "Выбор",
                data =
                    obj(
                        """{"selection_parent_id":10,"selection_requirements":{"spells":[{"id":22}]}}"""
                    ),
            )
        val spell = CatalogueItem(22, 5, "Огонёк", data = obj("""{"lvl":0,"classes":[91]}"""))
        val draft =
            CreationDraft(
                selected = mapOf("charClass" to 91),
                choices = mapOf("selection:10" to listOf("12")),
            )
        val items = listOf(caster, parent, child, spell)
        assertTrue(
            creationErrors(context(draft, items), 2).any { it.contains("Требуется заклинание") }
        )
        val ready =
            context(draft.copy(choices = draft.choices + ("cantrips" to listOf("22"))), items)
        val before = creationChoices(context(draft, items), 2).single { it.key == "selection:10" }
        assertContains(before.invalidOptions.getValue("12"), "Требуется заклинание")
        assertTrue(creationChoices(ready, 2).single { it.key == before.key }.invalidOptions.isEmpty())
        assertTrue(creationErrors(ready, 2).isEmpty(), creationErrors(ready, 2).joinToString())
        assertEquals(creationEvaluation(ready).data, creationEvaluation(ready).data)
    }

    @Test
    fun duplicateIdsInARestoredDraftCannotFillMultipleChoiceSlots() {
        val draft =
            CreationDraft(
                selected = mapOf("race" to 81),
                choices = mapOf("feats" to listOf("77", "77")),
            )
        val origin = race.copy(data = obj("""{"feat_choice":{"count":2}}"""))
        assertTrue(
            creationErrors(context(draft, listOf(origin, feat)), 1).any {
                it.contains("Черты происхождения")
            }
        )
    }

    @Test
    fun addingAMagicalFeatureToANonCasterCreatesOnlyTheRequiredCanonicalBook() {
        val nonCaster =
            CharacterSheet(
                "DND5",
                1,
                obj(
                    """{"values":{"lvl":{"level":1},"abilities_feats":[{"id":77,"choices":{"spell":[22]}}]}}"""
                ),
                1,
            )
        val magical =
            feat.copy(
                data =
                    obj(
                        """{"choices":[{"key":"spell","from_item_type_id":5,"grant_spells":true,"casting_ability":4}]}"""
                    )
            )
        val spell = CatalogueItem(22, 5, "Огонёк", data = obj("""{"lvl":0}"""))
        val changed =
            nonCaster.copy(
                data =
                    applySheetPatches(
                        nonCaster.data,
                        abilitySpellGrantPatches(nonCaster, mapOf(77L to magical, 22L to spell)),
                    )
            )
        assertEquals(JsonPrimitive(2), changed.values["spells"].objectValue()["schema_version"])
        assertEquals(
            JsonPrimitive(22),
            changed.values["spells"]
                .objectValue()["grants"]
                .arrayValue()
                .single()
                .objectValue()["id"],
        )
        assertTrue(changed.values["spells"].objectValue()["tabs"].arrayValue().isEmpty())
        val mundane =
            nonCaster.copy(data = obj("""{"values":{"lvl":{"level":1},"abilities_feats":[]}}"""))
        assertTrue(abilitySpellGrantPatches(mundane, emptyMap()).isEmpty())
    }

    @Test fun repeatableOriginChecksUniquenessAcrossBothSteps() {
        val repeated = feat.copy(data = obj("""{"category":"origin","repeatable":true,
            "choices":[{"key":"focus","source":"inline","unique_across_takes":true,
            "options":[{"value":1,"label":"Сила"},{"value":2,"label":"Ловкость"}]}]}"""))
        val bg = CatalogueItem(82, 11, "Происхождение", data = obj("""{"origin_feat_id":77}"""))
        val draft = CreationDraft(version = "2024", selected = mapOf("race" to 81L,"background" to 82L),
            backgroundAsi = mapOf("STR" to 2, "DEX" to 1),
            choices = mapOf("feats" to listOf("77"), "77|focus" to listOf("1"), "origin:77|focus" to listOf("1")))
        val ctx = context(draft, listOf(race, repeated, bg))
        assertTrue(creationErrors(ctx,1).any { it.contains("другим экземпляром") })
        assertTrue(creationErrors(ctx,3).any { it.contains("другим экземпляром") })
        val changed = ctx.copy(draft = pickCreationChoice(ctx,"origin:77|focus","2",1))
        assertTrue(creationErrors(changed,1).isEmpty())
        assertTrue(creationErrors(changed,3).isEmpty())
        val entries = creationEvaluation(changed).values["abilities_feats"].arrayValue()
        assertEquals(listOf(1,2), entries.map { it.jsonObject["choices"].objectValue()["focus"].arrayValue().single().number() })
    }
}
