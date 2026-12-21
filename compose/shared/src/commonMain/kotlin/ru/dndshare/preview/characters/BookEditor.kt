package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val stats=listOf("Не задана","Сила","Ловкость","Выносливость","Интеллект","Мудрость","Харизма")
private val modes=listOf("known" to "Известные","prepared" to "Подготавливаемые","spellbook" to "Книга заклинаний")

@Composable
internal fun BookEditor(page:SpellPage, tab:JsonObject?,close:()->Unit) {
    val sheet=page.sheet
    val items=page.derived.items
    val key=tab?.text("key")
    val other=sheet.values["spells"].objectValue()["tabs"].arrayValue().map { it.objectValue() }
        .filter { it.text("key")!=key }.mapNotNull { it["class_item_id"].referenceId() }.toSet()
    val choices=sheet.values["classes"].arrayValue().mapNotNull { entry ->
        val id=entry.referenceId() ?: return@mapNotNull null
        if (id in other) null else id.toString() to (items[id]?.name ?: entry.objectValue().text("name").ifBlank { "Класс №$id" })
    }
    val start=BookConfig.from(tab.objectValue())
    var config by remember(tab) { mutableStateOf(start) }
    var removing by remember { mutableStateOf(false) }
    FormDialog(onDismissRequest=close,title={ ShareHeading(when {
        removing -> "Удалить вкладку?"
        key==null -> "Новая вкладка"
        else -> "Настройки вкладки"
    }) },text={
        if (removing) Text("Вкладка «${start.name}» и её заклинания будут удалены. Дарованные заклинания останутся в книге.")
        else Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            ShareField(config.name,{ config=config.copy(name=it.take(100)) },Modifier.fillMaxWidth(),
                label={ Text("Название") },singleLine=true)
            ChooseRow("Класс",listOf("" to "Без класса")+choices,listOf(config.classId?.toString().orEmpty())) { value ->
                val id=value.toLongOrNull()
                val rule=id?.let { spellBookRules(sheet,buildJsonObject { put("class_item_id",it) },items)?.casting }
                config=config.copy(classId=id,name=choices.firstOrNull { it.first==value }?.second ?: config.name,
                    ability=rule?.ability ?: config.ability,mode=rule?.mode ?: config.mode)
            }
            ChooseRow("Режим",modes,listOf(config.mode)) { config=config.copy(mode=it) }
            ChooseRow("Базовая характеристика",stats.mapIndexed { i,name->i.toString() to name },listOf(config.ability.toString())) {
                config=config.copy(ability=it.toInt())
            }
            Counter("Бонус атаки",config.attack,-99..99) { config=config.copy(attack=it) }
            Counter("Бонус Сл",config.save,-99..99) { config=config.copy(save=it) }
            if (key!=null) ShareTextButton({ removing=true }) { Text("Удалить вкладку",color=MaterialTheme.colorScheme.error) }
        }
    },confirmButton={
        ShareButton({
            page.editor.checked(close) {
                if (removing) sheet.removeBook(requireNotNull(key)) else sheet.configureBook(key,config)
            }
        },enabled=page.editor.enabled && (removing || config.name.isNotBlank() && (key==null || config!=start))) {
            Text(if (removing) "Удалить" else "Сохранить")
        }
    },dismissButton={ ShareTextButton({ if(removing) removing=false else close() }) { Text("Отмена") } })
}

@Composable
internal fun PoolEditor(page:SpellPage,close:()->Unit) {
    val sheet=page.sheet
    val pools=sheet.values["spells"].objectValue()["slot_pools"].objectValue()
    val choices=listOf("long_rest","short_rest")
    fun read(pool:String):List<Int> {
        val rows=pools[pool].arrayValue().associate { it.jsonObject["level"].number() to it.jsonObject["total"].number() }
        return (1..9).map { rows[it] ?: 0 }
    }
    var selected by remember { mutableIntStateOf(0) }
    val before=remember(pools) { choices.associateWith(::read) }
    var updated by remember(pools) { mutableStateOf(before) }
    val current=choices[selected]
    FormDialog(onDismissRequest=close,title={ ShareHeading("Ячейки заклинаний") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            ScrollTabs(listOf("Долгий отдых","Короткий отдых"),selected) { selected=it }
            ShareHint("Задайте общее число ячеек. При уменьшении расход ограничится новым пределом. Ноль убирает круг.")
            val rows=updated.getValue(current)
            rows.forEachIndexed { index,total ->
                Counter("Круг ${index+1}",total,0..99) { next->
                    updated=updated+(current to rows.toMutableList().apply { set(index,next) })
                }
            }
        }
    },confirmButton={
        ShareButton({
            page.editor.checked(close) {
                val changed=choices.filter { before[it]!=updated[it] }
                sheet.configurePools(changed.associateWith { updated.getValue(it) })
            }
        },enabled=page.editor.enabled && updated!=before) { Text("Сохранить") }
    },dismissButton={ShareTextButton(close) { Text("Отмена") } })
}

@Composable
internal fun CasterSummary(page: SpellPage, tab: JsonObject, adjust: () -> Unit) {
    val score = page.derived.calculated?.tabs?.get(tab.text("key"))?.takeUnless { page.derived.missingEffects }
    val entries = listOf(
        "Базовая хар-ка" to stats.getOrNull(tab["casting_ability"].number()).orEmpty(),
        "Атака заклинанием" to (score?.let { signed(it.attack) } ?: "—"),
        "СЛ спасброска" to (score?.save?.toString() ?: "—"),
    )
    val count = if (LocalWindow.current == ShareWindow.Phone) 2 else 4
    val slots = if (page.editor.owner && tab.text("key").isNotBlank()) entries + ("Настройки вкладки" to "") else entries
    for (row in slots.chunked(count)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((title, value) in row) {
            val settings = title == "Настройки вкладки"
            ShareTile(Modifier.weight(1f).heightIn(min = 80.dp), padding = PaddingValues(12.dp),
                onClick = if (settings) adjust else null, enabled = !settings || page.editor.enabled) {
                ShareHint(title)
                if (settings) Icon(painterResource(Res.drawable.lucide_settings), null, Modifier.size(20.dp))
                else Text(value.ifBlank { "—" }, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
