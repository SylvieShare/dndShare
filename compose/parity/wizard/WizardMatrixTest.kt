package ru.dndshare.client

import java.io.File
import ru.dndshare.client.red.*
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

class WizardMatrixTest {
    private val profiles = File(System.getProperty("creation.profiles"))
    private val sample by lazy { read(File(System.getProperty("creation.matrix"))) }
    private fun read(file: File) = WireJson.parseToJsonElement(file.readText()).jsonObject
    private fun catalogue(rows: JsonElement) = rows.jsonArray.map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }
    private val editions get() = sample.getValue("editions").jsonArray.map { it.jsonObject }.also {
        assertEquals(setOf("2014", "2024"), it.map { edition -> edition.text("version") }.toSet())
    }

    @Test fun mixedExpertiseFollowsSelectedClassSkillsAndTools() {
        val rules=read(File(profiles,"creation.json"))
        val meta=HandbookMetadata(suggests=sample.getValue("suggests").jsonObject.mapValues { (_, rows) ->
            rows.jsonArray.map { WireJson.decodeFromJsonElement<Suggest>(it) }
        })
        var checked=0
        for(edition in editions){
            val items=catalogue(edition.getValue("items"))
            for(owner in items.filter { it.typeId==9L }){
                val base=CreationContext(CreationDraft(version=edition.text("version"),
                    selected=mapOf("charClass" to owner.id)),items,meta,rules)
                val offered=creationChoices(base,2)
                val mixed=offered.firstOrNull { it.requiresTraining && it.dictionaries["skill"]=="15" &&
                    it.dictionaries["tool"]=="5" } ?: continue
                val skills=offered.single { it.key=="classSkills" }
                val chosen=skills.options.take(skills.count).map { it.first }
                val tool=owner.data["tool_prof"].arrayValue().first().referenceId()
                val selected=listOf("skill:"+chosen.first(),"tool:"+tool)
                val ready=base.copy(draft=base.draft.copy(choices=mapOf("classSkills" to chosen,mixed.key to selected)))
                val choice=creationChoices(ready,2).single { it.key==mixed.key }
                assertNull(choice.issue(ready),owner.name)
                assertEquals(chosen.map { "skill:"+it }.toSet(),choice.options.map { it.first }.filter { it.startsWith("skill:") }.toSet())
                val sheet=creationEvaluation(ready)
                for(value in selected)assertEquals(2,characterChoiceRank(value,sheet,ready.items,meta),owner.name)
                val removed=ready.reconcileTraining(pickCreationChoice(ready,"classSkills",chosen.first(),skills.count))
                assertEquals(selected.drop(1),removed.draft.choices[mixed.key])
                checked++
            }
        }
        assertTrue(checked>0)
    }

    @Test fun firstLevelMagicForEveryClassAndAvailableSubclass() {
        val rules=read(File(profiles,"creation.json"))
        for(edition in editions){
            val version=edition.text("version")
            val items=catalogue(edition.getValue("items"))
            val base=CreationContext(CreationDraft(version=version),items,HandbookMetadata(),rules)
            val classes=base.catalogue.filter { it.typeId==9L }
            assertTrue(classes.isNotEmpty())
            var profiles=0
            var casters=0
            for(owner in classes){
                val children=if(owner.data["subclass_level"].number(3)==1)base.branches(owner) else emptyList()
                for(child in children.ifEmpty { listOf<CatalogueItem?>(null) }){
                    profiles++
                    val label="$version ${owner.name} ${child?.name.orEmpty()}"
                    val selected=buildMap {
                        put("charClass",owner.id)
                        if(child!=null)put("subclass",child.id)
                    }
                    val ctx=base.copy(draft=base.draft.copy(selected=selected))
                    val raw=listOfNotNull(owner,child).map { it.data["spellcasting"].objectValue() }
                        .lastOrNull { it["start_level"].number(1)<=1 && (it["ability"].number()>0 || it["cantrips_known"]!=null) }
                    val choices=creationChoices(ctx,2).filter { it.key=="cantrips" || it.key=="spells1" }
                    if(raw==null){
                        assertTrue(choices.isEmpty(),label)
                        assertNull(ctx.startingMagic,label)
                        continue
                    }
                    casters++
                    val picks=mutableMapOf<String,List<String>>()
                    for((circle,key) in listOf("cantrips","spells1").withIndex()){
                        val required=raw[if(circle==0)"cantrips_known" else "spells_known"].number()
                        val choice=choices.singleOrNull { it.key==key }
                        assertEquals(required,choice?.count ?: 0,label)
                        if(required==0)continue
                        val allowed=ctx.catalogue.filter { item ->
                            item.typeId==5L && item.data["lvl"].number()==circle &&
                                item.data["classes"].arrayValue().any { it.referenceId()==owner.id }
                        }.map { it.id.toString() }
                        assertEquals(allowed.toSet(),requireNotNull(choice).options.map { it.first }.toSet(),label)
                        assertTrue(allowed.size>=required,label)
                        picks[key]=allowed.take(required)
                    }
                    val ready=ctx.copy(draft=ctx.draft.copy(choices=picks))
                    val sheet=creationEvaluation(ready)
                    val tab=sheet.values["spells"].objectValue()["tabs"].arrayValue().single().jsonObject
                    val mode=owner.data["spellcasting"].objectValue().text("selection_mode").ifBlank {
                        if(raw["prepares"]==JsonPrimitive(true))"prepared" else "known"
                    }
                    assertEquals(mode,tab.text("mode"),label)
                    assertEquals(raw["ability"].number(),tab["casting_ability"].number(),label)
                    val entries=tab["spells"].arrayValue().map { it.jsonObject }
                    assertEquals(picks.values.flatten(),entries.map { it.text("id") },label)
                    for(entry in entries){
                        val prepared=mode!="known" && !(version=="2024" && mode=="spellbook") &&
                            entry.text("id") in picks["spells1"].orEmpty()
                        assertEquals(JsonPrimitive(prepared),entry["prepared"],label)
                    }
                }
            }
            assertTrue(casters>0 && profiles>=classes.size)
            println("$version: ${classes.size} classes, $profiles starting profiles, $casters casters")
        }
    }

    @Test fun compareEveryStarterBranchWithVue() {
        val rules = read(File(profiles, "creation.json"))
        fun parts(items: List<JsonObject>, picks: List<EquipmentPick>, gold: Int) = buildJsonObject {
            putJsonArray("items") {
                for (row in items) addJsonArray { add(row.getValue("item_id")); add(row.getValue("count")) }
            }
            putJsonArray("picks") {
                for (pick in picks) addJsonArray {
                    add(pick.key)
                    add(pick.count)
                    addJsonArray { pick.options.forEach { add(it.id) } }
                }
            }
            put("gold", gold)
        }
        for (edition in editions) {
            val rows = catalogue(edition.getValue("items"))
            val base = CreationContext(CreationDraft(version = edition.text("version")), rows, HandbookMetadata(), rules)
            val kits = edition.getValue("kits").jsonArray.map { it.jsonObject }
            assertEquals(rows.filter { it.typeId == 9L }.map { it.id }, kits.map { it["id"].referenceId() })
            for (kit in kits) {
                val id = requireNotNull(kit["id"].referenceId())
                val ctx = base.copy(draft = base.draft.copy(selected = mapOf("charClass" to id)))
                val label = ctx.draft.version + " " + ctx.item("charClass")?.name
                val plan = assertNotNull(equipmentPlan(ctx), label)
                assertEquals(kit["fixed"], parts(plan.fixed, plan.fixedPicks, plan.gold), label)
                val groups = buildJsonArray {
                    for (group in plan.groups) addJsonArray {
                        add(group.id)
                        addJsonArray {
                            for (branch in group.branches) addJsonArray {
                                add(branch.id)
                                add(parts(branch.items, branch.picks, branch.gold))
                            }
                        }
                    }
                }
                assertEquals(kit["groups"], groups, label)
            }
        }
    }

    @Test fun compareRedDocuments() {
        val core = RedCore(read(File(profiles, "red.json")))
        val items = catalogue(sample.getValue("red"))
        val rows = sample.getValue("redCases").jsonArray.map { it.jsonObject }
        assertEquals(core.roles.size * 3, rows.map { it.text("method") to it.text("role") }.distinct().size)
        val mismatches = mutableListOf<String>()
        for (row in rows) {
            val draft = RedDraft(
                name = "Test", role = row.text("role"), method = row.text("method"),
                rolls = row["rolls"].arrayValue().map { it.number() },
                skills = row["ranks"].objectValue().mapValues { it.value.number() },
                specializations = row["specializations"].objectValue().mapValues { it.value.jsonPrimitive.content },
            )
            val values = core.assemble(draft, items, false).getValue("values").jsonObject
            assertEquals(draft.role, values["roles"].arrayValue().first().jsonObject.text("key"))
            val installed = values["cyberware"].objectValue()["installations"].arrayValue()
                .associate { it.jsonObject.text("uid") to it.jsonObject.text("key") }
            fun sorted(entries: JsonElement?, describe: (JsonObject) -> String) =
                JsonArray(entries.arrayValue().map { describe(it.jsonObject) }.sorted().map(::JsonPrimitive))
            val actual = buildJsonObject {
                put("stats", values.getValue("stats"))
                put("hp", values["health"].objectValue().getValue("current"))
                put("humanity", values["humanity"].objectValue().getValue("current"))
                put("luck", values["luck"].objectValue().getValue("current"))
                put("cash", values["economy"].objectValue().getValue("cashEb").jsonPrimitive.double)
                put("choices", values["roles"].arrayValue().first().jsonObject.getValue("choices"))
                put("skills", sorted(values["skills"]) {
                    listOf(it.text("key"), it.text("rank"), it.text("specialization")).joinToString("|")
                })
                put("inventory", sorted(values["inventory"].objectValue()["entries"]) {
                    listOf(it.text("key"), it.text("count"), it.text("equipped")).joinToString("|")
                })
                put("implants", sorted(values["cyberware"].objectValue()["installations"]) {
                    listOf(it.text("key"), it.text("location"), installed[it.text("parentUid")].orEmpty()).joinToString("|")
                })
                put("programs", sorted(values["netrunning"].objectValue()["loadedPrograms"]) { it.text("key") })
            }
            val expected = row.getValue("expected").jsonObject
            assertEquals(expected.keys, actual.keys)
            for ((key, value) in actual) {
                val reference = expected.getValue(key)
                if (key == "cash" && value.jsonPrimitive.double == reference.jsonPrimitive.double) continue
                if (value != reference) {
                    val diff = if (value is JsonArray && reference is JsonArray)
                        (value - reference.toSet()).toString() + " vs " + (reference - value.toSet()).toString()
                    else "$value vs $reference"
                    mismatches.add("$key " + draft.role + " " + draft.method + " " + diff.take(300))
                }
            }
        }
        assertTrue(mismatches.isEmpty(), mismatches.take(12).joinToString("\n"))
    }

    @Test fun summariesMatchTheAvailableFirstLevelBranches() {
        val rules = read(File(profiles, "creation.json"))
        for (edition in editions) {
            val items = catalogue(edition.getValue("items"))
            val base = CreationContext(CreationDraft(version = edition.text("version")), items, HandbookMetadata(), rules)
            for (race in listOf(true, false)) {
                val field = if (race) "race" else "charClass"
                val branch = if (race) "subrace" else "subclass"
                for (parent in items.filter { it.typeId == (if (race) 8L else 9L) }) {
                    val ctx = base.copy(draft = chooseCreationItem(base, field, parent.id))
                    val fixed = ctx.summaryFor(parent).abilities.map { it.id }.toSet()
                    assertEquals(ctx.children(branch), base.branches(parent))
                    for (child in ctx.children(branch)) {
                        val selected = ctx.copy(draft = chooseCreationItem(ctx, branch, child.id))
                        val extras = ctx.summaryFor(child).abilities.map { it.id }.toSet()
                        assertTrue(fixed.intersect(extras).isEmpty(), child.name)
                        val visible = selected.features(race).filterNot {
                            race && it.data["choice_only"] == JsonPrimitive(true)
                        }.map { it.id }.toSet()
                        assertEquals(visible, fixed + extras, child.name)
                    }
                }
            }
        }
    }

    @Test fun fullCreation() {
        val rules = read(File(profiles, "creation.json"))
        val meta = HandbookMetadata(suggests = sample.getValue("suggests").jsonObject.mapValues { (_, rows) ->
            rows.jsonArray.map { WireJson.decodeFromJsonElement<Suggest>(it) }
        })
        val issues = mutableListOf<String>()
        for (edition in editions) {
            val version = edition.text("version")
            val editionId = edition.getValue("id").jsonPrimitive.long
            val items = catalogue(edition.getValue("items"))
            val races=items.filter { it.typeId==8L }
            val classes=items.filter { it.typeId==9L }
            val bg=items.filter { it.typeId==11L }
            for(i in 0 until maxOf(races.size,classes.size,bg.size)) {
                val cls=classes[i%classes.size]
                val race=races[i%races.size]
                val initial = CreationDraft(version = version, editionId = editionId, name = "QA",
                    assignments = creationStats.withIndex().associate { it.value to it.index })
                var ctx = CreationContext(initial, items, meta, rules)
                fun change(d:CreationDraft) { ctx=ctx.copy(draft=d) }
                fun choose(k:String,item:CatalogueItem) = change(chooseCreationItem(ctx,k,item.id))
                choose("race",race)
                ctx.children("subrace").firstOrNull()?.let { choose("subrace",it) }
                race.data["variants"].arrayValue().firstOrNull()?.let { change(chooseCreationVariant(ctx,it.jsonObject.text("value"))) }
                choose("charClass",cls)
                if (cls.data["subclass_level"].number()==1) ctx.children("subclass").firstOrNull()?.let { choose("subclass",it) }
                choose("background", bg[i % bg.size])
                if(version=="2024") change(ctx.draft.copy(backgroundAsi=ctx.backgroundAbilityOptions().take(3).associateWith { 1 }))
                for(step in 1..3) {
                    for (pass in 0..items.size) {
                        val before = ctx.draft
                        for(row in creationChoices(ctx,step)) {
                            val options=row.options.filter { it.first !in row.invalidOptions && it.first !in ctx.picked(row.key) }
                            for((id,_) in options.take((row.count-ctx.picked(row.key).size).coerceAtLeast(0))) change(pickCreationChoice(ctx,row.key,id,row.count))
                        }
                        if (before == ctx.draft) break
                        check(pass < items.size) { "Choice dependencies do not converge" }
                    }
                }
                val plan=equipmentPlan(ctx)!!
                val eq=buildJsonObject {
                    fun putRow(id:String,branch:String,picks:List<EquipmentPick>) {
                        putJsonObject(id) {
                            put("optionId",branch)
                            putJsonObject("picks") {
                                for(pick in picks) put(pick.key,JsonArray(List(pick.count){pick.options.firstOrNull()?.let{ JsonPrimitive(it.id) } ?: JsonNull}))
                            }
                        }
                    }
                    putRow("__fixed","",plan.fixedPicks)
                    for(group in plan.groups) group.branches.firstOrNull()?.let { putRow(group.id,it.id,it.picks) }
                }
                change(ctx.draft.copy(equipmentChoices=eq))
                val errors=(0..5).flatMap { creationErrors(ctx,it) }+equipmentErrors(ctx)
                if(errors.isNotEmpty()) issues.add("$version "+cls.name+" "+race.name+" "+errors.joinToString())
                val data=assembleCharacter(ctx)["values"].objectValue()
                assertEquals(cls.id,data["classes"].arrayValue().first().referenceId())
                assertEquals(race.id,data["race"].referenceId())
            }
        }
        assertTrue(issues.isEmpty(),issues.joinToString(" / "))
    }

    /** Reopen the first-level values with the same Go dispatcher as the actual sheet. */
    private fun opened(sheet: CharacterSheet, items:Map<Long,CatalogueItem>, metadata:HandbookMetadata): JsonObject {
        val derived = DndDerivedValues(sheet, items, metadata).tested()
        val totals = derived.metrics
        return buildJsonObject {
            putJsonArray("stats") {
                for (id in creationStats) {
                    val stat = totals.stats.getValue(id)
                    addJsonArray { add(stat.total); add(stat.modifier); add(stat.save.total) }
                }
            }
            put("proficiency", totals.proficiency)
            put("armor", totals.defense.total)
            put("castingBlocked",spellCastingBlocked(sheet,items,metadata))
            val untrained=sheet.copy(data=JsonObject(sheet.data+("values" to JsonObject(sheet.values-"proficiencies"))))
            put("untrainedBlocked",spellCastingBlocked(untrained,items,metadata))
            put("stealthDisadvantage",derived.gear.worn(false)?.data?.get("stealth_disadvantage")==JsonPrimitive(true))
            put("initiative", totals.initiative)
            put("speed", derived.speed())
            put("maximum", derived.hpMaximum())
            put("defenses", JsonArray(sheetDefenses(sheet, items).map {
                it.text("kind").ifBlank { "resistance" } + ":" + it["damage_type"].referenceId()
            }.sorted().map(::JsonPrimitive)))
        }
    }

    private fun importedDocument(row:JsonObject):JsonObject = assertNotNull(row["vueDocument"] as? JsonObject,
        "Regenerate the local reference with node parity/wizard.mjs")

    private fun verifyUndo(document:JsonObject,edits:List<SheetPatch>,label:String) {
        assertTrue(edits.isNotEmpty(),label)
        val changed=applySheetPatches(document,edits)
        val step=sheetHistoryStep(document,edits)
        assertEquals(document,applySheetPatches(changed,historyEdit(step,changed,false).patches),label)
        assertEquals(changed,applySheetPatches(document,historyEdit(step,document,true).patches),label)
    }

    @Test fun reopenVueCharactersWithoutRebuildingThem() {
        val metadata=HandbookMetadata(suggests=sample.getValue("suggests").jsonObject.mapValues { (_, rows) ->
            rows.jsonArray.map { WireJson.decodeFromJsonElement<Suggest>(it) }
        })
        val mismatches=mutableListOf<String>()
        for (edition in editions) {
            val items=catalogue(edition.getValue("items")).associateBy { it.id }
            val cases=edition.getValue("cases").jsonArray
            assertTrue(cases.isNotEmpty())
            for (raw in cases) {
                val row=raw.jsonObject
                val label=edition.text("version")+" "+row["selected"]+" "+row.text("raceVariant")
                val doc=importedDocument(row)
                val sheet=CharacterSheet("DND5",1,doc,1,true,1,"DND5e",edition.getValue("id").jsonPrimitive.long,edition.text("version"))
                val expected=row.getValue("opened").jsonObject
                val actual=opened(sheet,items,metadata)
                assertEquals(expected.keys,actual.keys)
                for ((key,value) in actual) if (value!=expected[key]) mismatches.add("$key $label $value vs ${expected[key]}")
                assertEquals(row["hp"],sheet.values["hp"].objectValue()["current"],label)
                val note=SheetPatch(path=sheetPath("values","notes"),value=JsonPrimitive("Правка после перехода"))
                val changes=reconcileFeatures(sheet,listOf(note),items,metadata)
                assertEquals(listOf(note),changes,label)
                verifyUndo(doc,changes,label)
                val synced=reconcileFeatures(sheet,emptyList(),items,metadata,syncGrants=true)
                if (synced.isNotEmpty()) verifyUndo(doc,synced,label)
                val updated=sheet.copy(data=applySheetPatches(doc,synced))
                val ids=updated.availableGrants(items).mapNotNull { it.referenceId() }.sorted()
                val grants=row.getValue("spells").jsonArray.map { it.jsonPrimitive.long }
                if (ids!=grants) mismatches.add("grants $label $ids vs $grants")
                assertTrue(reconcileFeatures(updated,emptyList(),items,metadata,syncGrants=true).isEmpty(),label)
            }
        }
        assertTrue(mismatches.isEmpty(),mismatches.groupBy { it.substringBefore(" ") }
            .map { (key,rows)->"$key (${rows.size}) ${rows.first().take(350)}" }.joinToString("\n"))
    }

    @Test fun reopenVueVampireWithAndWithoutLaterEdits() {
        val vampire=sample.getValue("vampire").jsonObject
        val limits=vampire.getValue("pointLimits").jsonObject
        val fields=vtmPointGroups.flatMap { it.second }.map { it.first }
        assertEquals(limits.keys,fields.toSet())
        assertEquals(fields.size,fields.distinct().size)
        val cases=vampire.getValue("cases").jsonArray
        assertEquals(2,cases.size)
        val fresh=importedDocument(cases.first().jsonObject).getValue("values").jsonObject
        assertEquals(setOf("char_name"),fresh.keys)
        assertEquals(20,testVampire(fresh).maximum)
        val doc=importedDocument(cases.last().jsonObject)
        val values=doc.getValue("values").jsonObject
        for ((group,section) in vtmPointGroups.withIndex()) for ((field,_) in section.second) {
            assertEquals(if(group==7) 10 else 5,limits[field].number(),field)
            assertEquals(limits[field],values[field],field)
        }
        val totals=testVampire(values)
        assertEquals(69L,totals.available)
        assertEquals(12,totals.current)
        assertEquals(20,totals.maximum)
        assertEquals("lethal",totals.nextWound(values,0)[0].jsonPrimitive.content)
        for(field in listOf("disciplines","backgrounds")) {
            val renamed=editVampireRow(values,field,2,"Величие")
            verifyUndo(doc,listOf(SheetPatch(path=sheetPath("values",field),value=renamed)),field)
            assertEquals(5,renamed[2].jsonObject["value"].number())
            assertEquals(values[field].arrayValue().filterIndexed { i,_ -> i!=2 },renamed.filterIndexed { i,_ -> i!=2 })
        }
    }

    @Test fun reopenVueRedCharactersWithoutRebuildingThem() {
        val core=RedCore(read(File(profiles,"red.json")))
        val items=catalogue(sample.getValue("red")).associateBy { it.redKey }
        val cases=sample.getValue("redCases").jsonArray
        assertEquals(core.roles.size*3,cases.size)
        for (raw in cases) {
            val row=raw.jsonObject
            val label=row.text("role")+" "+row.text("method")
            val doc=importedDocument(row)
            val actor=RedPlay(doc.getValue("values").jsonObject,core,items)
            val health=testRedHealth(actor)
            val expected=row.getValue("expected").jsonObject
            assertEquals(expected["hp"].number(),health.current,label)
            assertEquals(health.current,health.stats.maximum,label)
            assertEquals(expected["cash"].number(),actor.cash,label)
            val edit=SheetPatch(path=sheetPath("values","identity","handle"),value=JsonPrimitive("Новое имя"))
            verifyUndo(doc,listOf(edit),label)
        }
    }

    @Test fun compareVue() {
        val rules = read(File(profiles, "creation.json"))
        val meta = HandbookMetadata(suggests = sample.getValue("suggests").jsonObject.mapValues { (_, rows) ->
            rows.jsonArray.map { WireJson.decodeFromJsonElement<Suggest>(it) }
        })
        val mismatches = mutableListOf<String>()
        for (edition in editions) {
            val items = catalogue(edition.getValue("items"))
            assertTrue(edition.getValue("cases").jsonArray.isNotEmpty())
            for (row in edition.getValue("cases").jsonArray.map { it.jsonObject }) {
                val draft = CreationDraft(
                    version = edition.text("version"),
                    selected = row.getValue("selected").jsonObject.mapValues { it.value.jsonPrimitive.long },
                    raceVariant = row.text("raceVariant"),
                    equipmentChoices = row.getValue("kit").jsonObject,
                    persona = mapOf("alignment" to "Законно-добрый", "appearance" to "<p>Шрам</p>",
                        "traits" to "<p>Верность</p>", "age" to "35"),
                    assignments = creationStats.withIndex().associate { it.value to it.index },
                )
                val ctx = CreationContext(draft,items,meta,rules)
                val sheet = creationEvaluation(ctx)
                val values = sheet.values
                val book = values["spells"].objectValue()
                fun ids(rows: JsonElement?) = JsonArray(rows.arrayValue().map { it.jsonObject.getValue("id") }.sortedBy { it.number() })
                val result = buildJsonObject {
                    put("raceFeatures", ids(values["abilities_race"]))
                    put("classFeatures", ids(values["abilities_class"]))
                    put("feats", ids(values["abilities_feats"]))
                    put("saves", JsonArray(creationStats.filter { values[it].objectValue()["save_up"] == JsonPrimitive(true) }.map(::JsonPrimitive)))
                    put("proficiencies", JsonObject(values["proficiencies"].objectValue().filterValues { it.arrayValue().isNotEmpty() }
                        .mapValues { (_, labels) -> JsonArray(labels.arrayValue().distinct().sortedBy { it.jsonPrimitive.content }) }))
                    putJsonObject("skills") {
                        for (stat in creationStats) for ((key, skill) in values[stat].objectValue()["skills"].objectValue()) {
                            val rank = skill.objectValue()["up"].number()
                            if (rank > 0) put(key, rank)
                        }
                    }
                    put("notes", values.text("notes"))
                    put("identity", JsonObject(draft.persona.keys.associateWith { values.getValue("person_$it") }))
                    put("spells", ids(book["grants"]))
                    put("slots", book["slot_pools"] ?: buildJsonObject {
                        putJsonArray("long_rest") {}
                        putJsonArray("short_rest") {}
                    })
                    putJsonArray("tabs") {
                        for (tab in book["tabs"].arrayValue().map { it.jsonObject }) addJsonArray {
                            add(tab.getValue("class_item_id"))
                            add(tab.text("mode"))
                            add(tab.text("casting_ability"))
                        }
                    }
                    put("hp",values["hp"].objectValue()["current"].number())
                    put("speed",values["speed"].objectValue()["base"].number())
                    put("scores",JsonArray(creationStats.map { JsonPrimitive(sheet.statScore(it)) }))
                    put("defenses",JsonArray(values["defenses"].arrayValue()))
                }
                val expected = requireNotNull(row["opened"] as? JsonObject) { "Regenerate matrix.json with node parity/wizard.mjs" }
                // Keep comparing the raw legacy grant above. The new sheet starts
                // at the projected maximum instead of starting injured.
                val created = sheet.copy(data = ctx.testedCreation())
                val effective = opened(created,ctx.items,ctx.metadata)
                val hp = created.values["hp"].objectValue()
                val label = "${draft.version} ${draft.selected} ${draft.raceVariant}"
                assertEquals(row["hp"], hp["max"].objectValue()["base"], label)
                assertEquals(row["hp"], hp["history"].arrayValue().single().jsonObject["gain"], label)
                assertEquals(expected["maximum"], hp["current"], label)
                assertEquals(expected.keys,effective.keys)
                for ((key,actual) in effective) if (actual != expected[key])
                    mismatches.add("opened.$key ${draft.version} ${draft.selected} ${draft.raceVariant} $actual vs ${expected[key]}")
                for ((key,actual) in result) if (actual != row[key])
                    mismatches.add("$key ${draft.selected} ${draft.raceVariant} $actual vs ${row[key]}")
                assertNotNull(equipmentPlan(ctx),draft.selected.toString())
            }
        }
        assertTrue(mismatches.isEmpty(), mismatches.groupBy { it.substringBefore(" ") }
            .map { (key, rows) -> "$key (" + rows.size + ") " + rows.first().take(350) }.joinToString("\n"))
    }
}
