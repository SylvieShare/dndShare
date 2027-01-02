package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class OwnedFeatureEditsTest {
    private fun json(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private fun sheet(fields:String)=CharacterSheet("DND5",1,buildJsonObject { put("values",json(fields)) },4)
    private val metadata=HandbookMetadata()
    private val empty=json("{}")
    private val feat=CatalogueItem(71,7,"Знак прилива",data=json("""
      {"max_use":3,"prereq":{"min_stats":[{"ability":2,"value":13}]},"asi":[{"ability":1,"bonus":1}],
       "granted_spells":[{"spell":96,"ability":6}]}
    """))
    private val items=mapOf(feat.id to feat)
    private val base=sheet("""{"lvl":{"level":4},"STR":{"value":{"base":12,"bonuses":[{"title":"Вручную","value":2}]}},
      "DEX":{"value":{"base":12,"bonuses":[]}},"spells":{"tabs":[{"key":"bard"}],
      "grants":[{"id":45,"source":{"kind":"manual"},"note":"важно"}]}}""")
    private fun CharacterSheet.applyList(changes:List<SheetPatch>)=copy(data=applySheetPatches(data,changes))
    private fun CharacterSheet.feats()=values["abilities_feats"].arrayValue().map { it.jsonObject }
    private fun CharacterSheet.grants()=values["spells"].objectValue()["grants"].arrayValue()

    @Test fun unmetFeatIsRetainedAndReactivatesWithOneUndoStep() {
        val added=addOwnedFeature(base,FeatureSection.Feat,feat,empty,items,metadata)
        val inactive=base.applyList(added)
        assertEquals(14,inactive.statScore("STR"))
        assertEquals(JsonPrimitive(false),inactive.feats().single()["requirements_met"])
        assertEquals(3,inactive.feats().single()["count"].number())
        assertEquals(base.grants(),inactive.grants())
        assertTrue(ownedFeatures(inactive,items).isEmpty())
        val changes=reconcileFeatures(inactive,listOf(inactive.manualStatPatch("DEX",13)),items,metadata)
        assertEquals(changes.size,changes.map { it.path }.distinct().size)
        val active=inactive.applyList(changes)
        assertEquals(15,active.statScore("STR"))
        assertEquals(2,active.grants().size)
        assertEquals(base.grants().first(),active.grants().first())
        assertEquals(96L,active.grants().last().referenceId())
        assertNull(active.feats().single()["requirements_met"])
        val step=sheetHistoryStep(inactive.data,changes)
        assertEquals(inactive.data,active.applyList(historyEdit(step,active.data,false).patches).data)
        assertEquals(active.data,inactive.applyList(historyEdit(step,inactive.data,true).patches).data)
        val lower=reconcileFeatures(active,listOf(active.manualStatPatch("DEX",12)),items,metadata)
        assertEquals(inactive.data,active.applyList(lower).data)
        val removed=active.applyList(removeOwnedFeature(active,FeatureSection.Feat,active.feats().single(),items,metadata))
        assertEquals(14,removed.statScore("STR"))
        assertEquals(base.grants(),removed.grants())
        assertTrue(removed.feats().isEmpty())
    }

    @Test fun repeatChoicesStayUniqueAndRemovingOneKeepsTheOtherBonusAndState() {
        val many=feat.copy(data=json("""{"repeatable":true,"asi":[{"ability":1,"bonus":1}],
            "choices":[{"key":"way","unique_across_takes":true,"options":[{"value":"a"},{"value":"b"}]}]}"""))
        val source=mapOf(many.id to many)
        fun append(current:CharacterSheet,value:String)=current.applyList(addOwnedFeature(current,
            FeatureSection.Feat,many,json("""{"way":["$value"]}"""),source,metadata))
        val one=append(base,"a")
        assertFailsWith<IllegalArgumentException> { append(one,"a") }
        val both=append(one,"b")
        val ids=both.feats().map { it.text("uid") }
        assertTrue(ids[0]!=ids[1] && ids.all { it.isNotBlank() })
        assertEquals(16,both.statScore("STR"))
        val statuses=JsonArray(ids.map { json("""{"source":{"kind":"ability","item_id":71,
            "value_id":"abilities_feats","entry_key":"$it"}}""") })
        val legacy = json("""{"uid":"ambiguous","source":{"kind":"feature_action","item_id":71}}""")
        val current=both.applyList(listOf(SheetPatch(path=sheetPath("values","states"),value=JsonArray(statuses+legacy))))
        val final=current.applyList(removeOwnedFeature(current,FeatureSection.Feat,current.feats().first(),source,metadata))
        assertEquals(ids.last(),final.feats().single().text("uid"))
        assertEquals(15,final.statScore("STR"))
        assertEquals(listOf(statuses.last(),legacy),final.values["states"].arrayValue())
        val none=final.applyList(removeOwnedFeature(final,FeatureSection.Feat,final.feats().single(),source,metadata))
        assertTrue(none.values["states"].arrayValue().isEmpty())
    }

    @Test fun childSelectionCannotBeReplacedAndParentRemovalClearsOnlyItsOwnGroup() {
        val entries=mapOf(10L to CatalogueItem(10,4,"Набор"),
            11L to CatalogueItem(11,4,"Дар",data=json("""{"selection_parent_id":10}""")),
            12L to CatalogueItem(12,4,"Талант"))
        val current=sheet("""{"abilities_class":[{"id":10},{"id":11,"selection_source":10},{"id":12}],
            "states":[{"source":{"kind":"feature_action","item_id":11}},{"source":{"kind":"spell","item_id":11}}]}""")
        val rows=current.values["abilities_class"].arrayValue()
        assertFailsWith<IllegalArgumentException> {
            removeOwnedFeature(current,FeatureSection.Class,rows[1].jsonObject,entries,metadata)
        }
        assertFailsWith<IllegalArgumentException> {
            addOwnedFeature(base,FeatureSection.Class,entries.getValue(11),empty,entries,metadata)
        }
        val removed=current.applyList(removeOwnedFeature(current,FeatureSection.Class,rows.first().jsonObject,entries,metadata))
        assertEquals(12L,removed.values["abilities_class"].arrayValue().single().referenceId())
        assertEquals("spell",removed.values["states"].arrayValue().single().objectValue()["source"].objectValue().text("kind"))
    }

    @Test fun duplicateHiddenWrongSectionAndMissingSourcesAreRejected() {
        val owned=base.applyList(addOwnedFeature(base,FeatureSection.Feat,feat,empty,items,metadata))
        assertFailsWith<IllegalArgumentException> { addOwnedFeature(owned,FeatureSection.Feat,feat,empty,items,metadata) }
        assertFailsWith<IllegalArgumentException> { addOwnedFeature(base,FeatureSection.Race,feat,empty,items,metadata) }
        val hidden=feat.copy(hidden=true)
        assertFailsWith<IllegalArgumentException> { addOwnedFeature(base,FeatureSection.Feat,hidden,empty,mapOf(71L to hidden),metadata) }
        assertFailsWith<IllegalArgumentException> { removeOwnedFeature(owned,FeatureSection.Feat,owned.feats().first(),emptyMap(),metadata) }
        val edit=listOf(owned.manualStatPatch("DEX",13))
        assertEquals(edit,reconcileFeatures(owned,edit,emptyMap(),metadata))
    }

    @Test fun repeatSpellOwnersRemainIndependentAndGeneratedCopiesAreRetired() {
        val spellFeat = feat.copy(data = json("""{"repeatable":true,"choices":[{"key":"spell",
            "source":"item","from_item_type_id":5,"grant_spells":true,"slotless":true,"cast_level":1}]}"""))
        val catalogue = mapOf(71L to spellFeat)
        val current = sheet("""{"lvl":{"level":1},"abilities_feats":[{"id":71,"uid":"a","choices":{"spell":[90]}},
            {"id":71,"uid":"b","choices":{"spell":[90]}}],"spells":{"grants":[
            {"key":"feat:71:spell:90","id":90,"source":{"kind":"feat","item_id":71,"label":"Знак"}},
            {"key":"feat:71:spell:91","id":91,"note":"сохранить","source":{"kind":"feat","item_id":71}},
            {"key":"manual","id":90,"source":{"kind":"manual"}}]}}""")
        assertTrue(abilitySpellGrantPatches(current, emptyMap()).isEmpty())
        val synced = current.applyList(abilitySpellGrantPatches(current,catalogue))
        assertEquals(listOf("feat:71:spell:91","manual","ability:71:a:spell:90","ability:71:b:spell:90"),
            synced.grants().map { it.jsonObject.text("key") })
        assertTrue(abilitySpellGrantPatches(synced,catalogue).isEmpty())
        val removed = synced.applyList(removeOwnedFeature(synced,FeatureSection.Feat,synced.feats().first(),catalogue,metadata))
        assertEquals(listOf("feat:71:spell:91","manual","ability:71:b:spell:90"),
            removed.grants().map { it.jsonObject.text("key") })
    }

    @Test fun chosenLanguageFollowsTheFeatAndDoesNotBecomePermanent() {
        val linguist = feat.copy(data = json("""{"choices":[{"key":"languages","from_suggest_id":6}],
            "derived_effects":[{"kind":"language_proficiency","choice_key":"languages","target_from_choice":true}]}"""))
        val meta = HandbookMetadata(suggests = mapOf("6" to listOf(Suggest(8,6,"Орочий"))))
        val draft = CreationDraft(choices = mapOf("feats" to listOf("71"), "71|languages" to listOf("8")))
        val ctx = CreationContext(draft,listOf(linguist),meta,empty)
        val created = creationEvaluation(ctx)
        assertEquals(listOf("Орочий"),DndDerivedValues(created,ctx.items,meta).proficiencyGroups()["Языки"])
        val removed = created.applyList(removeOwnedFeature(created,FeatureSection.Feat,created.feats().single(),ctx.items,meta))
        assertNull(DndDerivedValues(removed,ctx.items,meta).proficiencyGroups()["Языки"])
    }

    @Test fun unavailableFixedOriginCannotBeReplacedByAnOldChoice() {
        val bg = CatalogueItem(88,11,"Фон",data=json("""{"origin_feat_id":71}"""))
        val draft = CreationDraft(version="2024",selected=mapOf("background" to 88L),
            choices=mapOf("originFeat" to listOf("72")),contentSources=json("""{"mode":"selected","ids":[5]}"""))
        val ctx = CreationContext(draft,listOf(bg,feat.copy(contentSources=listOf(Book(7,"Книга"))),
            feat.copy(id=72)),metadata,empty)
        assertTrue(creationErrors(ctx,3).any { it.contains("Черта предыстории недоступна") })
        assertTrue(creationFeats(ctx).isEmpty())
        assertNull(ctx.originFeat)
    }

    @Test fun epicBoonAndNormalFeatHaveDifferentScoreCaps() {
        val high=sheet("""{"lvl":{"level":19},"STR":{"value":{"base":20}}}""")
        for ((category,score) in listOf("general" to 20,"epic_boon" to 21)) {
            val item=feat.copy(data=json("""{"category":"$category","asi":[{"ability":1,"bonus":1}]}"""))
            val map=mapOf(item.id to item)
            val added=high.applyList(addOwnedFeature(high,FeatureSection.Feat,item,empty,map,metadata))
            assertEquals(score,added.statScore("STR"))
            val values=high.values.toMutableMap()
            applyAdvancementFeat(values,item,empty,metadata,high)
            assertEquals(score,values["STR"].objectValue()["value"].objectValue()["bonuses"].bonusTotal()+20)
        }
    }
}
