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

    @Test fun fullAndCompactVueDraftsUseCurrentCatalogueAndSeparateRepeatedRolls() {
        fun row(id:Long,type:Long,json:String="{}")=CatalogueItem(id,type,"№$id",data=WireJson.parseToJsonElement(json).jsonObject)
        val items=listOf(row(1,8),row(2,9),row(3,11),row(4,5,"""{"lvl":0}"""),row(5,5,"""{"lvl":1}"""),
            row(6,7),row(7,3,"""{"choice":{"key":"weapon"}}"""),row(8,4,"""{"selection_parent_id":9}"""),row(10,1))
        val core=CreationContext(CreationDraft(version="2024",editionId=2),items,HandbookMetadata(),profile("creation"))
        val series="""{"dice":[{"value":6},{"value":4},{"value":2},{"value":1}],"total":12}"""
        val old="""{"flowVersion":4,"step":5,"version":"2024","name":"Кира","race":{"id":1,"name":"Старое"},
            "charClass":{"id":2},"background":{"id":3},"scores":{"STR":12,"DEX":12,"CON":null},
            "statMethod":"roll","rollPool":[12,12,12,12,12,12],"rollSeries":${List(6){series}},
            "skillIds":[11,12],"raceSkillIds":[13],"raceLangIds":[21],"bgLangIds":[39],"classToolProficiencyIds":[99],
            "asiChoice":["STR"],"backgroundAsi":{"DEX":2,"CON":1},"featIds":[6],"featSelections":{"6":{"stat":[2]}},
            "abilitySelections":{"9":{"entries":[{"id":8,"choices":{"mode":["a"]}}]}},
            "spellIds":[4,5],"choices":{"7":[22]},"backgroundItemChoices":{"pack":10},"backgroundTakeGold":true,
            "buyStartingEquipment":true,"startingWealthRoll":{"gold":80,"multiplier":10,"rolls":[4,4]},
            "classEquipmentChoices":{"weapon":{"optionId":"a","picks":{"sword":[10]}}},
            "startingShopCart":[{"item_id":10,"count":3,"name":"Не брать","params":{}}],
            "equipment":[{"item_id":10,"count":2}],"persona":{"age":"27","traits":"Дерзкая",
                "portrait":{"upload_id":44,"url":"https://other.invalid/file"},"icon":{"upload_id":45}}}"""
        val draft=assertNotNull(core.priorDndDraft(old,false))
        assertEquals(6,draft.step)
        assertEquals(2L,draft.editionId)
        assertEquals("Кира",draft.name)
        assertEquals(2,draft.assignments.values.distinct().size)
        assertEquals(mapOf("STR" to 12,"DEX" to 12),creationScores(draft))
        assertEquals(6,draft.rolls.size)
        assertEquals(2,draft.backgroundAsi["DEX"])
        assertEquals(listOf("4"),draft.choices["cantrips"])
        assertEquals(listOf("5"),draft.choices["spells1"])
        assertEquals(listOf("22"),draft.choices["7|weapon"])
        assertEquals(listOf("2"),draft.choices["6|stat"])
        assertEquals(listOf("8"),draft.choices["selection:9"])
        assertEquals(listOf("a"),draft.choices["8|mode"])
        assertEquals(listOf("11","12"),draft.choices["classSkills"])
        assertEquals("№10",draft.cart.single().text("name"))
        assertEquals(2,draft.additionalEquipment.single()["count"].number())
        assertEquals(80,draft.wealth?.get("gold").number())
        assertEquals("Дерзкая",draft.persona["traits"])
        assertEquals("/api/storage/images/44",draft.portraitUpload?.text("url"))
        assertEquals(45L,draft.iconUploadId)
        assertNull(core.copy(draft=CreationDraft()).priorDndDraft(old,false))
        val compact=assertNotNull(core.priorDndDraft("""{"version":"2024","step":1,"statMethod":"pointbuy","scores":{"INT":15}}""",true))
        assertEquals(4,compact.step)
        assertEquals(15,creationScores(compact)["INT"])
        val totals=assertNotNull(core.priorDndDraft("""{"version":"2024","statMethod":"roll","scores":{"WIS":12},"rollPool":[8,17,12,13,16,10]}""",false))
        assertTrue(totals.rolls.isEmpty())
        assertEquals(12,creationScores(totals)["WIS"])
        assertFails { core.priorDndDraft(old.replace("12,12,12","9,10,12"),false) }
        assertFails { core.priorDndDraft(old.replace("item_id","missing"),false) }
    }

    @Test fun previousRedWizardMapsEveryRoleAndMethodAndBothStepFormats() {
        val core=RedCore(profile("red"))
        for (role in core.roles) for (method in listOf("complete","streetrat","edgerunner")) {
            val name=role.text("key")
            val rollCount=when(method) { "streetrat" -> 1; "edgerunner" -> 10; else -> 0 }
            val draft=core.priorDraft("""{"stepKey":"lifepath","draft":{"schemaVersion":2,
                "method":"$method","role":"$name","statRolls":${List(rollCount){1}},
                "nativeLanguage":"中文","lifepath":{"family":"Город"},"roleLifepath":{"team":"Север"},
                "skills":[{"key":"language","rank":2,"specialization":"Streetslang"},
                          {"key":"language","rank":4,"specialization":"中文"}],
                "cart":[{"key":"coat","count":2,"pool":"fashion","location":"chest"}]}}""")
            assertEquals(1,draft.step)
            assertEquals(rollCount,draft.rolls.size)
            assertEquals("中文",draft.language)
            assertEquals(2,draft.skills["language"])
            assertEquals("Город",draft.life["family"])
            assertEquals("Север",draft.roleLife["team"])
            assertEquals(RedLine("coat",2,"fashion","chest"),draft.cart.single())
            assertEquals(name,core.template(draft).text("key"))
            assertEquals(core.stats.size,core.attributes(draft).size)
        }
        val old="""{"step":6,"draft":{"role":"tech","method":"streetrat","schemaVersion":1,"statRolls":[1],
            "roleChoices":{"field":4,"upgrade":2,"fabrication":2,"invention":0},"kitChoices":{"gun":1}}}"""
        val converted=core.priorDraft(old)
        assertEquals(5,converted.step)
        assertTrue(converted.rolls.isEmpty())
        assertEquals(1,converted.kit["gun"])
        assertEquals("4",converted.roleChoices?.text("field"))
        assertFailsWith<IllegalArgumentException>{core.priorDraft(old.replace("tech","unknown"))}
        assertFails { core.priorDraft(old.replace("schemaVersion","unknown")) }
    }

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

    @Test fun pointBudgetChargesTheLastStepAndChangingMethodKeepsOnlyTheDice() {
        assertEquals(listOf(1,1,1,1,1,2,2,null),(8..15).map(::nextScoreCost))
        val rolled=CreationDraft().rollScores(kotlin.random.Random(123))
        assertEquals(6,rolled.rolls.size)
        assertTrue(rolled.rolls.all { it.size==4 && it.all { value -> value in 1..6 } })
        assertEquals(rolled.scorePool().sortedDescending(),rolled.scorePool())
        assertEquals(9,listOf(1,1,3,5).keptTotal())
        val point=rolled.assignScore("DEX",0).changeScoreMethod("point")
        assertTrue(point.assignments.isEmpty())
        assertEquals(27,pointBuyRemaining(point))
        val last=point.buyScore("STR",15).buyScore("DEX",15).buyScore("CON",14)
        assertEquals(2,pointBuyRemaining(last))
        val spent=last.buyScore("CON",15)
        assertEquals(0,pointBuyRemaining(spent))
        assertSame(spent,spent.buyScore("INT",9))
        assertEquals(2,pointBuyRemaining(spent.buyScore("DEX",14)))
        assertSame(spent,spent.changeScoreMethod("point"))
        val quick=spent.quickScores(listOf("CHA","CHA","unknown"))
        assertEquals(15,creationScores(quick)["CHA"])
        assertEquals(6,creationScores(quick).size)
        assertEquals(27,pointBuyRemaining(quick.changeScoreMethod("point")))
        assertEquals(rolled,quick.changeScoreMethod("roll"))
    }

    @Test fun unassignReturnsExactlyOneDieAndNeverStealsAUsedSlot() {
        val totals=listOf(15,12,12,11,10,9)
        val before=CreationDraft(method="roll",priorTotals=totals).assignScore("STR",1).assignScore("DEX",2)
        assertSame(before,before.assignScore("CON",1))
        val next=before.assignScore("STR",null).assignScore("CON",1)
        assertEquals(mapOf("DEX" to 12,"CON" to 12),creationScores(next))
        assertEquals(totals,next.changeScoreMethod("array").changeScoreMethod("roll").scorePool())
        assertTrue(next.copy(rolls=List(6){ listOf(1,1,1,7) }).scorePool().isEmpty())
        assertTrue(next.copy(priorTotals=totals.drop(1)).scorePool().isEmpty())
    }

    @Test fun switchingAssignmentsKeepsEqualRollsDistinct() {
        val draft = CreationDraft(method = "roll", rolls = List(6) { listOf(1, 3, 4, 5) })
        val assigned = draft.assignScore("DEX", 1).assignScore("STR", 0).assignScore("STR", 1)
        assertEquals(mapOf("DEX" to 0, "STR" to 1), assigned.assignments)
        assertEquals(listOf(12, 12), creationScores(assigned).values.toList())
    }

    @Test fun oldRedDraftKeepsRepeatedSpecializationsAndNativeLanguageGrant(){
        val core=RedCore(profile("red"))
        val source="""{"stepKey":"skills","draft":{"schemaVersion":2,"role":"solo","method":"complete",
            "nativeLanguage":"Русский","homeArea":"Порт","cart":[{"key":"ammo-arrow-basic","count":1000}],
            "skills":[{"key":"language","rank":5,"specialization":"Русский"},
                {"key":"language","rank":3,"specialization":"Японский","uid":"japanese"},
                {"key":"language","rank":2,"specialization":"Streetslang"},
                {"key":"science","rank":2,"specialization":"Биология"},
                {"key":"science","rank":4,"specialization":"Химия","uid":"chemistry"},
                {"key":"martial-arts","rank":1,"specialization":"Дзюдо"},
                {"key":"martial-arts","rank":2,"specialization":"Карате","uid":"karate"},
                {"key":"play-instrument","rank":0,"specialization":"Орган","uid":"organ"}]}}"""
        val draft=core.priorDraft(source)
        assertEquals(1000,draft.cart.single().count)
        assertEquals(5,draft.nativeRank)
        assertEquals(listOf("Японский","Биология","Химия","Дзюдо","Карате","Орган"),draft.extraSkills.map { it.name })
        assertEquals(core.skillCost(core.ranks(draft))+1+3+2+4+2+4,core.skillCost(draft))
        assertEquals(draft,WireJson.decodeFromString<RedDraft>(WireJson.encodeToString(draft)))
        assertFailsWith<IllegalArgumentException>{core.addSpecialization(draft,"language"," яПОнский ")}
        assertFailsWith<IllegalArgumentException>{core.addSpecialization(draft,"language","Русский")}
        assertFailsWith<IllegalArgumentException>{core.addSpecialization(draft,"science","биология")}
        assertFailsWith<IllegalArgumentException>{core.addSpecialization(draft,"athletics","Пример")}
        assertTrue(core.specialtyOptions(draft.method("streetrat")).isEmpty())
        val skills=core.assemble(draft.copy(cart=emptyList()),listOf(CatalogueItem(2,1,"other")),true)
            .getValue("values").jsonObject.getValue("skills").jsonArray.map { it.jsonObject }
        assertEquals(5,skills.single { it.text("specialization")=="Русский" }["rank"].number())
        assertEquals(2,skills.single { it.text("uid")=="karate" }["rank"].number())
        assertEquals(0,skills.single { it.text("uid")=="organ" }["rank"].number())
    }

    @Test fun incompleteStatsKeepOnlyValidAllocations(){
        val core=RedCore(profile("red"))
        val items=listOf(CatalogueItem(2,1,"other"))
        fun assemble(draft:RedDraft)=core.assemble(draft,items,true).getValue("values").jsonObject
        for (invalid in listOf(RedDraft(method="streetrat"),RedDraft(method="edgerunner",rolls=listOf(3,5)),
            RedDraft(method="streetrat",rolls=listOf(11)),
            RedDraft(method="streetrat",rolls=listOf(3),stats=mapOf("WILL" to 1)),RedDraft(stats=mapOf("BODY" to 10)),
            RedDraft(stats=mapOf("BODY" to 8)))){
            val values=assemble(invalid)
            assertTrue(values["stats"].objectValue().values.all { it.number()==core.minStat })
            assertTrue(values["creation"].objectValue()["statRolls"].arrayValue().isEmpty())
            assertEquals(20,values["health"].objectValue()["current"].number())
            assertEquals(core.minStat,values["luck"].objectValue()["current"].number())
        }
        val less=RedDraft(stats=mapOf("WILL" to 4))
        assertEquals(4,assemble(less)["stats"].objectValue()["WILL"].number())
        assertEquals(8,assemble(less)["stats"].objectValue()["REF"].number())
    }

    @Test fun restoredRecipesRespectTheCurrentCatalogueWithoutLosingPendingSelections() {
        val core = RedCore(profile("red"))
        fun recipe(key: String) = CatalogueItem(5, 1, key, data = buildJsonObject {
            put("red_key", key); put("red_kind", "pharmaceutical")
        })
        val a = recipe("a")
        val b = recipe("b")
        val draft = RedDraft(role = "medtech", roleChoices = WireJson.parseToJsonElement(
            """{"surgery":1,"pharmaceuticals":2,"cryosystem":1,"knownRecipes":["b","a"]}""").jsonObject)
        val pending = core.recipeSelection(draft, emptyList())
        assertNotNull(pending.issue)
        assertEquals(draft.roleChoices, pending.repairedChoices)
        val stale = core.recipeSelection(draft, listOf(a,a,b.copy(hidden = true)))
        assertEquals(listOf(a), stale.available)
        assertNotNull(stale.issue)
        assertFalse(stale.enabled(a))
        val repaired = draft.copy(roleChoices = stale.repairedChoices)
        val allowed = core.recipeSelection(repaired, listOf(a,b))
        assertEquals(listOf("a"), allowed.selected)
        assertNull(allowed.issue)
        assertTrue(allowed.enabled(b))
        assertEquals(1, core.roleChoices(repaired)["surgery"].number())
        val reduced = core.updateRolePoints(draft, "pharmaceuticals", 1)
        val one = core.recipeSelection(reduced, listOf(a,b))
        assertEquals(listOf("b"), one.selected)
        assertFalse(one.enabled(a))
        assertTrue(one.enabled(b))
        val duplicate = draft.copy(roleChoices = WireJson.parseToJsonElement(
            """{"pharmaceuticals":2,"knownRecipes":["a","a"]}""").jsonObject)
        assertNotNull(core.validate(duplicate,0))
        assertEquals(listOf(JsonPrimitive("a")), core.recipeSelection(duplicate,listOf(a))
            .repairedChoices["knownRecipes"].arrayValue())
        assertFailsWith<IllegalArgumentException> { core.assemble(draft, listOf(a), false) }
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
