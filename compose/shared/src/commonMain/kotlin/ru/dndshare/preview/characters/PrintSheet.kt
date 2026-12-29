package ru.dndshare.preview.characters

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*

internal data class PrintSection(
    val name:String,val values:List<Pair<String,String>>,val compact:Boolean=false,val portrait:PrintPortrait?=null,
)

internal fun printSections(derived: DndDerivedValues,vampire:VampireTotals?=null): List<PrintSection> = buildList {
    val sheet = derived.sheet
    val values = sheet.values
    val dnd = sheet.templateName == "DND5"
    fun section(label: String, compact: Boolean = false, block: MutableList<Pair<String, String>>.() -> Unit) {
        val entries = buildList(block).filter { it.second.isNotBlank() }
        if (entries.isNotEmpty()) add(PrintSection(label, entries, compact))
    }
    section("Персонаж") {
        add("Система" to (sheet.sourceName + " " + sheet.sourceVersion).trim())
        add("Происхождение" to sheet.subtitle())
        if (dnd) {
            add("Уровень" to values["lvl"].objectValue().text("level"))
            add("Опыт" to values["lvl"].objectValue().text("exp"))
            add("Предыстория" to values["background"].objectValue().label())
            add("Мировоззрение" to values.text("person_alignment"))
        }
    }
    if (dnd) {
        section("Владения и языки") {
            for ((group,entries) in derived.proficiencyGroups()) add(group to entries.filter(String::isNotBlank).distinct().joinToString(", "))
        }
        section("Защиты и уязвимости",true) {
            val kinds = defenseNames
            val types = derived.metadata.suggests["12"].orEmpty().associateBy { it.id }
            for (rule in sheetDefenses(sheet,derived.items).distinctBy { it.text("kind") to it["damage_type"].referenceId() }) {
                val type = rule["damage_type"].referenceId() ?: continue
                val kind = rule.text("kind")
                add((kinds[kind] ?: kind) to (types[type]?.value ?: "Тип №$type"))
            }
        }
        section("Ресурсы",true) {
            resourceControls(sheet, derived.items,limits=derived.metrics.rest.pools).forEach { add(it.title to "${it.value} / ${it.total}") }
        }
        section("Действия") {
            for (row in featureActions(sheet, derived.items)) add(row.title to
                plain(row.description).ifBlank { featureActionTypes[row.type].orEmpty() })
        }
        section("Способности и черты") {
            for (row in ownedFeatures(sheet, derived.items)) add(row.item.name to
                plain(row.item.data.text("desc").ifBlank { row.item.data.text("description") }).ifBlank { row.item.nameEn ?: "—" })
        }
        val model = normalizeInventorySpaces(values["items"].objectValue())
        for (space in model["sections"].arrayValue().filterIsInstance<JsonObject>()) {
            section(space.text("name").ifBlank { "Снаряжение" }) {
                for (entry in inventorySpaceEntries(model, space.text("id"))) {
                    add(inventoryName(entry, derived.items) to entry["count"].number(1).toString())
                }
            }
        }
        section("Монеты",true) {
            val amounts = values["money"].objectValue()["amounts"].objectValue()
            listOf("Медные","Серебряные","Золотые","Электрум","Платиновые").forEachIndexed { i, name ->
                add(name to amounts.text((i+1).toString()))
            }
        }
        val book = values["spells"].objectValue()
        section("Ячейки заклинаний",true) {
            for ((pool,label) in listOf("long_rest" to "Длительный отдых","short_rest" to "Короткий отдых")) {
                for (slot in book["slot_pools"].objectValue()[pool].arrayValue().filterIsInstance<JsonObject>()) {
                    val total = slot["total"].number()
                    val left = (total-slot["used"].number()).coerceAtLeast(0)
                    add(label+" · круг "+slot["level"].number() to "$left / $total")
                }
            }
        }
        val spells = book["tabs"].arrayValue().filterIsInstance<JsonObject>().map {
            it.label().ifBlank { "Заклинания" } to it["spells"].arrayValue()
        } + listOf("Дарованные заклинания" to book["grants"].arrayValue())
        for ((heading,rows) in spells) {
            section(heading) {
                for (spell in rows) {
                    val item = derived.items[spell.referenceId()]
                    val level = item?.data?.get("lvl").number(-1)
                    val details = buildList {
                        add(when { level == 0 -> "Заговор"; level > 0 -> "Круг $level"; else -> "—" })
                        if (spell.objectValue()["prepared"]==JsonPrimitive(true)) add("Подготовлено")
                        if (item!=null) {
                            val info=spellPresentation(item.data)
                            if (info.traits.isNotEmpty()) add(info.traits.joinToString(" · "))
                            if (info.parameters.isNotEmpty()) add(info.parameters.joinToString(" · ") { it.first+" "+it.second })
                            if (info.condition.isNotBlank()) add(info.condition)
                            if (info.material.isNotBlank()) add(info.material)
                            if (info.description.isNotBlank()) add(plain(info.description))
                        }
                    }
                    add((item?.name ?: spell.objectValue().label().ifBlank { "Заклинание" }) to details.joinToString("\n"))
                }
            }
        }
    } else if (sheet.templateName == "VTM20") {
        section("Личность") {
            add("Заметки" to plain(values.text("notes")))
            for ((key,title) in listOf("clan" to "Клан", "nature" to "Натура", "mask" to "Маска",
                "persona" to "Амплуа", "sire" to "Сир", "clan_weakness" to "Слабость клана")) add(title to plain(values.text(key)))
        }
        for ((title, points) in vtmPointGroups) section(title,true) {
            for ((key, label) in points) add(label to values[key].number().toString())
        }
        for ((key, label) in listOf("disciplines" to "Дисциплины", "backgrounds" to "Дополнения")) section(label) {
            for (record in values[key].arrayValue().filterIsInstance<JsonObject>()) add(record.text("name") to record.text("value"))
        }
        section("Здоровье") {
            val marks = values["health"].arrayValue()
            for ((i,pair) in woundLevels.withIndex()) {
                val severity = when ((marks.getOrNull(i) as? JsonPrimitive)?.contentOrNull) {
                    "bashing" -> "Ушиб"
                    "lethal" -> "Летальное ранение"
                    "aggravated" -> "Тяжёлое ранение"
                    else -> "—"
                }
                add((pair.first+" "+pair.second).trim() to severity)
            }
        }
        section("Запас крови и опыт",true) {
            add("Доллары" to runCatching { walletAmount(values["money"].objectValue()["amounts"].objectValue(),"1").toString() }.getOrDefault("—"))
            val totals=requireNotNull(vampire)
            add("Кровь" to (totals.current.toString() + " / " + totals.maximum))
            add("Всего опыта" to (totals.earned?.toString() ?: "—"))
            add("Потрачено" to (totals.spent?.toString() ?: "—"))
            add("Доступно" to (totals.available?.toString() ?: "—"))
        }
    } else {
        section("Характеристики") {
            for ((key, value) in values["stats"].objectValue()) {
                val score = (value as? JsonPrimitive)?.contentOrNull ?: value.objectValue().text("value")
                add(key to score)
            }
        }
    }
    if (sheet.templateName!="VTM20") section("Личность") {
        listOf("age" to "Возраст", "height" to "Рост", "weight" to "Вес", "eyes" to "Глаза", "hair" to "Волосы",
            "skin" to "Кожа", "traits" to "Черты характера", "ideals" to "Идеалы", "bonds" to "Привязанности",
            "flaws" to "Слабости", "backstory" to "История", "allies" to "Союзники", "appearance" to "Внешность")
            .forEach { (key, label) -> add(label to plain(values.text("person_$key"))) }
        add("Заметки" to plain(values.text("notes")))
    }
}

@Composable
internal fun PrintSheet(id: String) {
    val nav = LocalNav.current
    val printer = LocalPrinter.current
    val engine=LocalSheetEngine.current
    val space = LocalSpace.current
    val request = rememberRequest(space, id) {
        val saved = try { space.characters.open(id) }
        catch (failure: Problem) {
            if (failure.status != 0) throw failure
            space.characters.cached(id) ?: throw failure
        }
        val sheet = saved.displayed
        val catalogue = space.catalogue
        when (sheet.templateName) {
            "CYBERPUNK_RED" -> {
                val entries = try { catalogue.red() }
                catch (failure: Problem) {
                    if (failure.status!=0) throw failure
                    catalogue.cachedRed() ?: throw failure
                }
                val actor = RedPlay(sheet.values,redCore(),entries.associateBy { it.redKey })
                PrintModel(sheet.name,redPrintSections(actor,actor.modifiers(engine)),portraitUrl=sheet.portrait,portraitLayout=PortraitLayout.Red)
            }
            else -> {
                val data = if (sheet.templateName=="DND5") space.sheetLibraries.load(id,sheet)
                    else Library(HandbookMetadata(),emptyMap())
                val raw=DndDerivedValues(sheet,data.entries,data.metadata)
                val derived=if (sheet.templateName=="DND5") raw.evaluate(engine) else raw
                val vampire=if (sheet.templateName=="VTM20") vampireTotals(sheet.values,engine) else null
                PrintModel(sheet.name,printSections(derived,vampire),if (sheet.templateName=="DND5") dndFront(derived) else null,
                    sheet.portrait,if (sheet.templateName=="VTM20") PortraitLayout.Vampire else PortraitLayout.Fantasy)
            }
        }.copy(sharedVersion=sheet.version.takeIf { sheet.userId!=space.user?.id })
    }
    WatchSharedSheet(id,request.value?.sharedVersion,request)
    if (request.value==null && request.failureStatus in setOf(401,403,404)) {
        SheetFallback(request)
        return
    }
    val media=LocalMedia.current
    val codec=LocalPhotos.current
    val sheet=request.value
    val portrait=sheet?.portraitUrl?.let { url ->
        rememberRequest(space,id,media,codec,url,sheet.portraitLayout) {
            PrintPortrait.prepare(url,sheet.portraitLayout,media,requireNotNull(codec))
        }
    }
    var error by remember(id) { mutableStateOf(false) }
    val previous=nav.history().dropLast(1).lastOrNull()
    val sheetPath=previous?.takeIf { it.substringBefore('?')=="/char/$id" } ?: "/char/$id"
    PaperPreview(request,{ nav.replace(sheetPath) },printer!=null,error,portrait) { model ->
        error = runCatching {
            requireNotNull(printer).print(model.name,printDocument(model.name,model.sections,model.front))
        }.isFailure
    }
}
