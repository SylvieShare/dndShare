package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class PrintSection(val name: String, val values: List<Pair<String, String>>)

private fun escapeHtml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

/** Self-contained print document. Only static markup and escaped text ever reach the platform printer. */
internal fun printDocument(name: String, sections: List<PrintSection>): String = buildString {
    append("""<!doctype html><html lang="ru"><head><meta charset="UTF-8">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'">
        <style>
        @page {size:A4; margin:14mm}
        body {font:10.5pt sans-serif; color:#15151b; margin:0}
        header {border-bottom:2px solid #25252a; padding-bottom:10px; margin-bottom:12px}
        small {font-size:9pt; letter-spacing:2px; text-transform:uppercase}
        h1,h2 {font-family:Georgia,serif; overflow-wrap:anywhere; margin:0}
        h1 {font-size:26pt; margin-top:5px}
        h2 {font-size:15pt; break-after:avoid; margin-top:13px; padding:6px 0; border-bottom:1px solid #333}
        table {table-layout:fixed; width:100%; border-collapse:collapse}
        tr {page-break-inside:avoid}
        td,th {text-align:left; vertical-align:top; border-bottom:1px solid #ccc; padding:5px 3px;
               white-space:pre-wrap; overflow-wrap:anywhere}
        th {width:35%}
        </style></head><body><header><small>DnD Share · Лист персонажа</small><h1>""")
    append(escapeHtml(name))
    append("</h1></header>")
    for (section in sections) {
        append("<h2>").append(escapeHtml(section.name)).append("</h2><table>")
        for ((key, value) in section.values) {
            append("<tr><th>").append(escapeHtml(key)).append("</th><td>")
            append(escapeHtml(value)).append("</td></tr>")
        }
        append("</table>")
    }
    append("</body></html>")
}

internal fun printSections(derived: DndDerivedValues): List<PrintSection> = buildList {
    val sheet = derived.sheet
    val values = sheet.values
    val dnd = sheet.templateName == "DND5"
    fun section(label: String, block: MutableList<Pair<String, String>>.() -> Unit) {
        val entries = buildList(block).filter { it.second.isNotBlank() }
        if (entries.isNotEmpty()) add(PrintSection(label, entries))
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
        val hp = values["hp"].objectValue()
        section("Основные показатели") {
            add("Хиты" to (hp["current"].number().toString() + " / " + derived.hpMaximum()))
            add("Временные хиты" to hp["temp"].number().toString())
            add("Класс доспеха" to derived.armor.total.toString())
            add("Скорость" to derived.speed().toString())
            add("Инициатива" to signed(derived.initiativeScore()))
            add("Мастерство" to signed(sheet.proficiency()))
        }
        section("Характеристики и спасброски") {
            creationStats.forEachIndexed { index, stat ->
                val score = derived.score(stat)
                add(statTitles[index] to "$score  (" + signed(abilityModifier(score)) + ")    Спасбросок " +
                    signed(derived.checks(stat).save.bonus))
            }
        }
        section("Навыки") {
            for (stat in creationStats) for (skill in derived.checks(stat).skills) {
                add(skill.title to signed(skill.bonus))
            }
        }
        section("Ресурсы") {
            resourceControls(sheet, derived.items).forEach { add(it.title to "${it.value} / ${it.total}") }
        }
        section("Действия") {
            for (row in featureActions(sheet, derived.items)) add(row.title to
                plain(row.description).ifBlank { featureActionTypes[row.type].orEmpty() })
        }
        section("Способности и черты") {
            for (row in ownedFeatures(sheet, derived.items)) add(row.item.name to
                plain(row.item.data.text("desc")).ifBlank { row.item.nameEn ?: "—" })
        }
        val model = normalizeInventorySpaces(values["items"].objectValue())
        for (space in model["sections"].arrayValue().filterIsInstance<JsonObject>()) {
            section(space.text("name").ifBlank { "Снаряжение" }) {
                for (entry in inventorySpaceEntries(model, space.text("id"))) {
                    add(inventoryName(entry, derived.items) to entry["count"].number(1).toString())
                }
            }
        }
        section("Монеты") {
            val amounts = values["money"].objectValue()["amounts"].objectValue()
            listOf("Медные","Серебряные","Золотые","Электрум","Платиновые").forEachIndexed { i, name ->
                add(name to amounts.text((i+1).toString()))
            }
        }
        for (tab in values["spells"].objectValue()["tabs"].arrayValue().filterIsInstance<JsonObject>()) {
            section(tab.label().ifBlank { "Заклинания" }) {
                for (spell in tab["spells"].arrayValue()) {
                    val item = derived.items[spell.referenceId()]
                    val level = item?.data?.get("lvl").number(-1)
                    add((item?.name ?: spell.objectValue().label().ifBlank { "Заклинание" }) to
                        when { level == 0 -> "Заговор"; level > 0 -> "Круг $level"; else -> "—" })
                }
            }
        }
    } else if (sheet.templateName == "VTM20") {
        section("Личность") {
            for ((key,title) in listOf("clan" to "Клан", "nature" to "Натура", "mask" to "Маска",
                "persona" to "Амплуа", "sire" to "Сир", "clan_weakness" to "Слабость клана")) add(title to plain(values.text(key)))
        }
        for ((title, points) in vtmPointGroups) section(title) {
            for ((key, label) in points) add(label to values[key].number().toString())
        }
        for ((key, label) in listOf("disciplines" to "Дисциплины", "backgrounds" to "Дополнения")) section(label) {
            for (record in values[key].arrayValue().filterIsInstance<JsonObject>()) add(record.text("name") to record.text("value"))
        }
        section("Запас крови и опыт") {
            val blood = values["blood_pool"].objectValue()
            add("Кровь" to (blood["current"].number().toString() + " / " + blood["max"].number(20)))
            add("Всего опыта" to values.text("xp_total"))
            add("Потрачено" to values.text("xp_spent"))
        }
    } else {
        section("Характеристики") {
            for ((key, value) in values["stats"].objectValue()) {
                val score = (value as? JsonPrimitive)?.contentOrNull ?: value.objectValue().text("value")
                add(key to score)
            }
        }
    }
    section("Личность") {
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
    val space = LocalSpace.current
    val request = rememberRequest(space, id) {
        val saved = try { space.characters.open(id) }
        catch (failure: Problem) {
            if (failure.status != 0) throw failure
            space.characters.cached(id) ?: throw failure
        }
        val sheet = saved.displayed
        val catalogue = space.catalogue
        val data = catalogue.offline(sheet.sourceId)
        val items = data?.entries ?: catalogue.references(sheet.data)
        val sections = printSections(DndDerivedValues(sheet, items, data?.metadata ?: HandbookMetadata()))
        sheet.name to sections
    }
    var error by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ShareTextButton(nav::back) { Text("Назад") }
            Text("Печать", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            if (printer != null) ShareButton({
                request.value?.let { (name, sections) ->
                    error = runCatching { printer.print(name, printDocument(name, sections)) }.isFailure
                }
            }, enabled = request.value != null) { Text("Напечатать") }
        }
        if (error || printer == null) ShareHint("Не удалось открыть системный диалог печати.")
        Loaded(request) { (name, sections) ->
            Page {
                Display(name, 34f)
                for (section in sections) {
                    ShareHeading(section.name)
                    for ((key,value) in section.values) {
                        if (value.length < 48) ShareValueRow(key, value)
                        else { Kicker(key); Text(value) }
                    }
                    HorizontalDivider(color = Share.colors.border)
                }
            }
        }
    }
}
