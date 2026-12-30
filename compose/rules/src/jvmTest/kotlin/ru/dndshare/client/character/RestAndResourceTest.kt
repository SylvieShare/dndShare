package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class RestAndResourceTest {
    private fun json(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private fun sheet(fields:String)=CharacterSheet("DND5",1,buildJsonObject { put("values",json(fields)) },4)
    private fun CharacterSheet.applyList(changes:List<SheetPatch>)=copy(data=applySheetPatches(data,changes))
    private val base=sheet("""{
        "lvl":{"level":4},"CON":{"value":{"base":14}},
        "hp":{"current":7,"max":{"base":18},"temp":3,"hitDice":[{"die":"d8","total":2,"used":1},{"die":"d10","total":1,"used":0}]},
        "resources":[{"title":"Утро","color_point":"#defabc","total":4,"value":1,"short_rest":true,"other":"keep"}],
        "abilities_story":[{"id":11,"count":1,"resource_version":1}],
        "spells":{"slot_pools":{"short_rest":[{"level":1,"used":1}],"long_rest":[{"level":2,"used":1}]}}
    }""")
    private val lamp=CatalogueItem(11,18,"Свет",data=json("""
        {"max_use":4,"dawn_recovery":{"mode":"roll","formula":"1к4 + 1"}}
    """))
    private val items=mapOf(lamp.id to lamp)

    @Test fun shortRestUsesOnlyChosenDiceAndNeverRollsAgainWhenReplaying() {
        var calls=0
        val outcome=prepareRest(DndDerivedValues(base,items).tested(),"short",mapOf("d8" to 1,"d10" to 1)) { side ->
            calls++
            if (side==8) 6 else 3
        }
        assertEquals(2,calls)
        assertEquals(11,outcome.recovered)
        assertEquals(listOf(8,5),outcome.rolls.map { it.rolled })
        assertEquals(listOf(8,3),outcome.rolls.map { it.amount })
        assertEquals(outcome.recovered,outcome.rolls.sumOf { it.amount })
        val changed=base.applyList(outcome.changes)
        assertEquals(18,changed.values["hp"].objectValue()["current"].number())
        assertEquals(3,changed.values["hp"].objectValue()["temp"].number())
        assertTrue(changed.hitPools().all { it.remaining==0 })
        assertEquals(4,changed.values["resources"].arrayValue()[0].objectValue()["value"].number())
        val slots=changed.values["spells"].objectValue()["slot_pools"].objectValue()
        assertEquals(0,slots["short_rest"].arrayValue()[0].objectValue()["used"].number())
        assertEquals(1,slots["long_rest"].arrayValue()[0].objectValue()["used"].number())
        val step=sheetHistoryStep(base.data,outcome.changes)
        assertEquals(base.data,changed.applyList(historyEdit(step,changed.data,false).patches).data)
        assertEquals(changed.data,base.applyList(historyEdit(step,base.data,true).patches).data)
        assertEquals(2,calls)
        assertFailsWith<IllegalArgumentException> { prepareRest(DndDerivedValues(base,items).tested(),"short",mapOf("d8" to 2)) }
        assertFailsWith<IllegalArgumentException> { prepareRest(DndDerivedValues(base,items).tested(),"short",mapOf("d12" to 1)) }
    }

    @Test fun singleDicePersistWithoutRefreshingSlotsAndFinishOnceAcrossReloads() {
        var hero=base
        fun spend(name:String, face:Int) {
            val step=DndDerivedValues(hero,items).tested().spendHitDie(name) { face }
            assertEquals("dice_roll",step.event.type)
            assertEquals(face,step.event.data["result"].objectValue()["parts"].arrayValue().first()
                .objectValue()["rolls"].arrayValue().single().number())
            val before=hero
            hero=hero.applyList(listOf(step.patch))
            assertEquals(before.values["spells"],hero.values["spells"])
            assertEquals(before.values["resources"],hero.values["resources"])
            assertEquals(base.values["hp"].objectValue()["temp"],hero.values["hp"].objectValue()["temp"])
        }
        spend("d10",1)
        assertEquals(3,hero.shortRestProgress()?.healed)
        assertFailsWith<IllegalArgumentException> { DndDerivedValues(hero,items).tested().spendHitDie("d10") { error("used") } }
        spend("d8",8)
        val derived=DndDerivedValues(hero,items).tested()
        assertEquals(11,hero.shortRestProgress()?.healed)
        assertEquals(8,hero.shortRestProgress()?.applied)
        assertFailsWith<IllegalArgumentException> { derived.spendHitDie("d8") { error("full") } }
        val finish=prepareRest(derived,"short") { error("must not reroll") }
        val receipt=finish.events(derived,"short").last().data
        assertEquals(11,receipt["hpRecovered"].number())
        assertEquals(listOf("d10","d8"),receipt["hitDiceSpent"].arrayValue().map { it.objectValue().text("die") })
        val done=hero.applyList(finish.changes)
        assertNull(done.shortRestProgress())
        assertEquals(18,done.values["hp"].objectValue()["current"].number())
        assertEquals(4,done.values["resources"].arrayValue().first().objectValue()["value"].number())
        assertTrue(prepareRest(DndDerivedValues(done,items).tested(),"short").changes.isEmpty())
        assertNull(hero.applyList(prepareRest(derived,"long").changes).shortRestProgress())
    }

    @Test fun individualAndBatchShareOneReceiptEvenWhenFirstDieHealsZero() {
        val hero=sheet("""{"CON":{"value":6},"hp":{"max":10,"current":0,"ds_failure":1,
            "hitDice":[{"die":"d6","total":2,"used":0}]}}""")
        val die=DndDerivedValues(hero,emptyMap()).tested().spendHitDie("d6") { 1 }
        val first=hero.applyList(listOf(die.patch))
        assertEquals(0,first.shortRestProgress()?.healed)
        assertEquals(1,first.values["hp"].objectValue()["ds_failure"].number())
        val derived=DndDerivedValues(first,emptyMap()).tested()
        val finish=prepareRest(derived,"short",mapOf("d6" to 1)) { 5 }
        val data=finish.events(derived,"short").single().data
        assertEquals(3,data["hpRecovered"].number())
        assertEquals(2,data["hitDiceSpent"].arrayValue().single().objectValue()["count"].number())
        assertEquals(0,first.applyList(finish.changes).values["hp"].objectValue()["ds_failure"].number())
    }

    @Test fun shortRestStopsBeforeRollingUnneededDiceAndOnlyLogsActualHealing() {
        val hero=sheet("""{"hp":{"current":9,"max":10,"temp":2,"hitDice":[
            {"die":"d8","total":3,"used":0},{"die":"d10","total":1,"used":0}]},"CON":{"value":14}}""")
        val derived=DndDerivedValues(hero,emptyMap()).tested()
        var rolls=0
        val short=prepareRest(derived,"short",mapOf("d10" to 1,"d8" to 3)) {
            assertEquals(8,it)
            rolls++
            6
        }
        assertEquals(1,rolls)
        assertEquals(1,short.recovered)
        assertEquals(8,short.rolls.single().rolled)
        assertEquals(1,short.rolls.single().amount)
        val after=hero.applyList(short.changes)
        assertEquals(listOf(1,0),after.hitPools().map { it.used })
        val event=short.events(derived,"short").single().data
        assertEquals(1,event["hpRecovered"].number())
        assertEquals(json("""{"die":"d8","count":1}"""),event["hitDiceSpent"].arrayValue().single())
        val full=prepareRest(DndDerivedValues(after,emptyMap()).tested(),"short",mapOf("d8" to 1)) {
            error("A full character must not roll")
        }
        assertTrue(full.changes.isEmpty())
        assertTrue(full.rolls.isEmpty())
    }

    @Test fun zeroHealingStillSpendsTheDieAndContinuesToNextRoll() {
        val hero=sheet("""{"hp":{"current":3,"max":4,"hitDice":[{"die":"d6","total":3,"used":0}]},"CON":{"value":6}}""")
        val faces=listOf(1,4).iterator()
        val short=prepareRest(DndDerivedValues(hero,emptyMap()).tested(),"short", mapOf("d6" to 3)) { faces.next() }
        assertEquals(listOf(0,1),short.rolls.map { it.amount })
        assertEquals(2,hero.applyList(short.changes).hitPools().single().used)
    }

    @Test fun restHistoryAndSheetAgreeWhenPenaltyExceedsBase() {
        val source=CatalogueItem(7,3,"Стойкость",data=json("""{"hp_bonuses":[{"base":8}]}"""))
        val hero=sheet("""{"lvl":{"level":1},"abilities_race":[{"id":7}],"CON":{"value":10},
            "hp":{"current":0,"max":{"base":10,"bonuses":[{"value":-15}]},"temp":3,
            "ds_success":1,"ds_failure":2,"hitDice":[{"die":"d8","total":1,"used":0}]}}""")
        val fallback=DndDerivedValues(hero,mapOf(7L to source))
        val derived=fallback.tested()
        assertEquals(3,derived.hpMaximum())
        assertEquals(derived.hpMaximum(),fallback.hpMaximum())
        assertEquals(derived.hpMaximum(),derived.healthHistory().sumOf { it.amount })
        val result=hero.applyList(prepareRest(derived,"short",mapOf("d8" to 1)) { 8 }.changes)
        val hp=result.values["hp"].objectValue()
        assertEquals(3,hp["current"].number())
        assertEquals(3,hp["temp"].number())
        assertEquals(0,hp.getValue("ds_failure").number())
        assertEquals(0,hp.getValue("ds_success").number())
        assertEquals(0,result.hitPools().single().remaining)
        val idle=hero.applyList(prepareRest(derived,"short").changes)
        assertEquals(hero.values["hp"],idle.values["hp"])
    }

    @Test fun repeatedLegacyPoolsAreMergedBeforeSpendingAndLongRestHonorsEdition() {
        val old=sheet("""{"hp":{"current":1,"max":30,"hitDice":[{"die":"d8","total":2,"used":1},
            {"die":"к8","total":1,"used":1},{"die":"d6","total":2,"used":1}]},"CON":{"value":10}}""")
        val edited=old.applyList(prepareRest(DndDerivedValues(old,emptyMap()).tested(),"short",mapOf("d8" to 1)) { 5 }.changes)
        assertEquals(2,edited.hitPools().size)
        assertEquals(3,edited.hitPools().first().used)
        assertEquals(2,DndDerivedValues(edited,emptyMap()).tested().metrics.rest.hitDice)
        assertEquals(4,DndDerivedValues(edited.copy(sourceVersion="2024"),emptyMap()).tested().metrics.rest.hitDice)
        val derived=DndDerivedValues(edited,emptyMap()).tested()
        val long=prepareRest(derived,"long")
        val fresh=edited.applyList(long.changes)
        assertEquals(listOf(2,0),derived.longRestDice().map { it.count })
        assertEquals(fresh.hitPools().map { it.remaining },derived.longRestDice().map { it.availableAfter })
        assertEquals(2,long.restoredDice.single().count)
        assertEquals("d8",long.restoredDice.single().pool.die)
        assertEquals(2,long.events(derived,"long").single().data["hitDiceRecovered"].number())
        assertEquals(listOf(1,1),fresh.hitPools().map { it.used })
        val updated=edited.copy(sourceVersion="2024")
        val modern=DndDerivedValues(updated,emptyMap()).tested()
        val all=prepareRest(modern,"long")
        assertEquals(listOf(3,1),all.restoredDice.map { it.count })
        assertTrue(updated.applyList(all.changes).hitPools().all { it.used==0 })
    }

    @Test fun dawnValidatesBeforeRollingAndDoesNotRerollAFullSource() {
        for (formula in listOf("1d4 + 1","d20","2К6+4","100d1000","1")) assertTrue(validDawnFormula(formula))
        for (formula in listOf("","0d6","3d1","d6+","101d6","1d4-2","d1001","10001","x")) assertFalse(validDawnFormula(formula))
        val outcome=prepareRest(DndDerivedValues(base,items).tested(),"dawn") { 4 }
        assertEquals(3,outcome.rolls.single().amount)
        val receipt=outcome.events(DndDerivedValues(base,items).tested(),"dawn").single().data
        val row=receipt["recovery"].arrayValue().single().jsonObject
        assertEquals("1d4+1",row.text("formula"))
        assertEquals(5,row["rolled"].number())
        assertEquals(1,row["before"].number())
        assertEquals(4,row["after"].number())
        assertEquals(listOf(JsonPrimitive(4)),row["dice"].arrayValue().toList())
        val fresh=base.applyList(outcome.changes)
        assertEquals(4,resourceControls(fresh,items).last().value)
        val repeat=prepareRest(DndDerivedValues(fresh,items).tested(),"dawn") { error("Full pool rolled again") }
        assertTrue(repeat.changes.isEmpty() && repeat.rolls.isEmpty())
        val invalid=lamp.copy(data=json("""{"max_use":4,"dawn_recovery":{"mode":"roll","formula":"1d4-1"}}"""))
        assertFailsWith<IllegalArgumentException> { prepareRest(DndDerivedValues(base,mapOf(11L to invalid)).tested(),"dawn") { error("Invalid die") } }
    }

    @Test fun dawnTracksCopiesByUidAndReportsExpiredTargetsAndCooldowns() {
        val blade=CatalogueItem(44,19,"Клинок",data=json("""{
            "selected_target":{"title":"Цель","duration_dawns":2,"cooldown_dawns":1},
            "confirmed_uses":[{"key":"charge","title":"Удар"}],
            "use_resources":[{"key":"glow","title":"Свет","max_use":4,"activation":"carried","dawn_recovery":{"mode":"full"}}]
        }"""))
        val source=sheet("""{"lvl":{"level":2},"weapon":[
            {"uid":"a","item_id":1,"magic_item_id":44,"params":{"magic":{"resource_counts":{"glow":1},
             "use_cooldowns":{"charge":1},"selected_target":{"name":"Орк","status":"active","selected":true,"dawns_left":1}}}},
            {"uid":"b","item_id":1,"magic_item_id":44,"params":{"magic":{"resource_counts":{"glow":2},
             "use_cooldowns":{"charge":3},"selected_target":{"name":"Волк","status":"defeated","dawns_left":1}}}}
        ]}""")
        val derived=DndDerivedValues(source,mapOf(44L to blade)).tested()
        val target=selectedWeaponTargets(source,derived.items).first()
        assertNull(target.changeEvent("select"))
        assertEquals("a",target.changeEvent("defeat")!!.data.text("instanceUid"))
        val weapon=source.values["weapon"].arrayValue().first().jsonObject
        val use=json("""{"id":"bolt","title":"Молния"}""")
        val miss=weaponUseStateEvent(weapon,derived.items,use,"hit")
        assertEquals("bolt",miss.data.text("weaponUseId"))
        assertEquals("hit",miss.data.text("stepKey"))
        assertFalse("stepKey" in weaponUseStateEvent(weapon,derived.items,use).data)
        val outcome=prepareRest(derived,"dawn") { error("Full recovery cannot roll") }
        val record=outcome.events(derived,"dawn").single().data
        fun rows(key:String)=record[key].arrayValue().map { it.jsonObject }
        assertEquals(mapOf("a" to "expired","b" to "ready"),rows("selectedTargets").associate { it.text("uid") to it.text("status") })
        assertEquals(mapOf("a" to 0,"b" to 2),rows("cooldowns").associate { it.text("uid") to it["after"].number() })
        assertEquals(2,rows("recovery").map { it.text("key") }.distinct().size)
        assertEquals(listOf(2,3),rows("recovery").map { it["rolled"].number() }.sorted())
        assertTrue(rows("recovery").all { it["after"].number()==4 })
    }

    @Test fun manualResourcesClampPreserveUnknownMetadataAndNeverOverwriteAnotherDraft() {
        val first=ResourceDraft.read(base)
        val input=first.add().update(1,"title",JsonPrimitive("Метка")).update(1,"total",JsonPrimitive(3))
            .update(1,"color_point",JsonPrimitive("#a38bfc")).update(1,"long_rest",JsonPrimitive(true))
            .update(0,"total",JsonPrimitive(0)).move(1,0)
        val patches=input.changes(base)
        val changed=base.applyList(patches)
        val rows=changed.values["resources"].arrayValue().map { it.jsonObject }
        assertEquals(listOf("Метка","Утро"),rows.map { it.text("title") })
        assertEquals(0,rows[1]["value"].number())
        assertEquals("keep",rows[1].text("other"))
        assertEquals(1,input.remove(0).rows.size)
        assertFailsWith<IllegalArgumentException> { input.changes(changed) }
        assertTrue(first.changes(base).isEmpty())
    }

    @Test fun visibilityControlsDuplicationWithoutDisablingEffectsOrRest() {
        val action=lamp.copy(data=json("""{"max_use":4,"resource_color":"#abcdef","rollback_long_rest":true,
            "feature_actions":[{"title":"Свет","uses_resource":true,"action_type":"action"}]}"""))
        val records=mapOf(11L to action)
        val all=resourceList(base,records)
        assertEquals(2,all.all.size)
        val manual=all.all.first()
        val spell=all.all.last()
        assertEquals(listOf(manual),all.shown)
        assertEquals("#defabc",resourceDisplayColor(manual,records))
        assertEquals("#abcdef",resourceDisplayColor(spell,records))
        val shown=ResourceDraft.read(base).show(spell,true)
        assertEquals(all.all,resourceList(base.applyList(shown.changes(base)),records).shown)
        val refreshed=base.applyList(prepareRest(DndDerivedValues(base,records).tested(),"long").changes)
        assertEquals(4,resourceControls(refreshed,records).last().value)
        assertEquals(0,resourcePosition(manual,1))
        assertEquals(4,resourcePosition(manual,4))
        assertFailsWith<IllegalArgumentException> { resourcePosition(manual,5) }
    }

    @Test fun exportSharedRestScenariosForTheVueClient() {
        val spent=mapOf("d8" to 1,"d10" to 1)
        val damaged=base.applyList(prepareRest(DndDerivedValues(base,items).tested(),"short",spent) { 2 }.changes)
        val exports=buildJsonArray {
            for ((kind,original) in listOf("short" to base,"long" to damaged,
                "long" to damaged.copy(sourceVersion="2024"),"dawn" to base)) {
                val sheet=original.copy(sourceVersion=original.sourceVersion.ifBlank { "2014" })
                val result=prepareRest(DndDerivedValues(sheet,items).tested(),kind,if (kind=="short") spent else emptyMap()) { 2 }
                val next=sheet.applyList(result.changes)
                val pools=resourceList(next,items)
                add(buildJsonObject {
                    put("kind",kind);put("edition",sheet.sourceVersion)
                    put("values",sheet.values);put("after",next.values)
                    put("items",WireJson.encodeToJsonElement(items.values.toList()))
                    put("rolls",buildJsonArray {
                        if (kind=="short") for ((die,roll) in spent.keys.zip(result.rolls))
                            add(buildJsonObject { put("die",die);put("amount",roll.amount) })
                    })
                    put("resources",buildJsonArray {
                        for (row in pools.all) add(buildJsonArray {
                            add(row.key);add(resourceDisplayColor(row,items));add(row.value);add(row.total);add(row in pools.shown)
                        })
                    })
                })
            }
        }
        val dir=java.nio.file.Files.createDirectories(java.nio.file.Path.of("build/test-rest"))
        java.nio.file.Files.writeString(dir.resolve("client.json"),exports.toString())
        ru.dndshare.testing.verifyRules("rest", exports)
    }
    @Test fun trainingEditsKeepHandbookAndCustomTagsIndependent() {
        val hero=sheet("""{"proficiencies":{"Доспехи":["Лёгкие"],"Навигация":[{"title":"У штурвала","extra":3}]}}""")
        val draft=TrainingDraft.read(hero)
        assertFailsWith<IllegalArgumentException> { draft.drop("Доспехи") }
        assertFailsWith<IllegalArgumentException> { draft.section("Навигация") }
        assertFailsWith<IllegalArgumentException> { draft.add("Доспехи"," лёгкие ") }
        val added=draft.section("Ремёсла").add("Ремёсла","Плотник").add("Языки","Общий")
        val next=hero.applyList(added.changes(hero))
        assertEquals(3,next.values["proficiencies"].objectValue()["Навигация"].arrayValue()[0].jsonObject["extra"].number())
        assertEquals(listOf("Плотник"),TrainingDraft.read(next).tags("Ремёсла"))
        assertFailsWith<IllegalArgumentException> { draft.changes(next) }
        assertTrue(added.remove("Ремёсла",0).drop("Ремёсла").tags("Ремёсла").isEmpty())
    }

    @Test fun defensesLeaveOtherSourcesAndUnknownMetadataAlone() {
        val hero=sheet("""{"lvl":{"level":4},"defenses":[{"damage_type":2,"kind":"immunity","custom":7}],"abilities_story":[{"id":11}]}""")
        val source=lamp.copy(data=json("""{"defenses":[{"kind":"resistance","damage_type":4}]}"""))
        val records=mapOf(source.id to source)
        val draft=DefenseDraft.read(hero)
        val edit=draft.update(0,kind="resistance").add()
        assertFailsWith<IllegalArgumentException> { edit.changes(hero) }
        val next=hero.applyList(edit.update(1,damage=6).changes(hero))
        assertEquals(7,next.values["defenses"].arrayValue().first().jsonObject["custom"].number())
        assertEquals(2,next.values["defenses"].arrayValue().size)
        assertEquals(3,sheetDefenses(next,records).size)
        val emptied=next.applyList(DefenseDraft.read(next).remove(1).remove(0).changes(next))
        assertEquals(4L,sheetDefenses(emptied,records).single()["damage_type"].referenceId())
    }
}
