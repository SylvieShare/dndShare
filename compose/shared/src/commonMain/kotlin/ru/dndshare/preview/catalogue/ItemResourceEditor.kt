package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun ItemResourceEditor(scope:FormScope,schema:List<JsonObject>,row:JsonObject,depth:Int,
    branch:EntryBranch,change:(JsonObject)->Unit) {
    val fields=schema.filterNot { it.fixed() }.associateBy { it.text("key") }
    val mode=row.stockMode()
    val separate=branch.path=="use_resources"
    val open=branch.expanded["stock"] ?: (separate || mode!=StockMode.None)
    var remove by remember { mutableStateOf(false) }
    ShareValueRow(if (separate) "Запас" else "Основной ресурс",if (open) "Свернуть" else mode.label,
        filled=true,onClick={branch.expanded["stock"]=!open})
    if (!open) return
    val modes=StockMode.entries.filter { it.field in fields || it==StockMode.None && !separate }
    ChooseRow("Расчёт запаса",modes.map { it.name to it.label },listOf(mode.name)) { key ->
        val next=StockMode.valueOf(key)
        if (next==StockMode.None && mode!=StockMode.None) remove=true else change(stockModeChange(row,next))
    }
    if (remove) ShareDialog(onDismissRequest={remove=false},title={ShareHeading("Убрать основной ресурс?")},
        text={Text("Запас и правила восстановления будут удалены при сохранении.")},
        confirmButton={ShareButton({remove=false;change(stockModeChange(row,StockMode.None))},destructive=true){Text("Убрать")}},
        dismissButton={ShareTextButton({remove=false}){Text("Отмена")}})
    if (mode==StockMode.None) return
    val keys=when (mode) {
        StockMode.Fixed,StockMode.Manual -> listOf("max_use")
        StockMode.Stat -> listOf("max_use_stat","max_use_stat_multiplier","max_use_bonus","max_use_min")
        StockMode.Level -> listOf("max_use_level_multiplier","max_use_bonus","max_use_min")
        else -> emptyList()
    }
    if (mode==StockMode.Initial) InitialStock(row,change)
    if (mode==StockMode.Scaling) ShareHint("Задайте число использований в разделе «Развитие с уровнем».")
    EntryFields(scope,(keys+"resource_color").mapNotNull { fields[it] },row,depth,branch,false,change)
    val rest=when {
        row["rollback_short_rest"]==JsonPrimitive(true) -> "full"
        row["short_rest_recovery"]?.let { it!=JsonNull }==true -> "partial"
        else -> "none"
    }
    if ("rollback_short_rest" in fields) {
        val options=buildList {
            add("none" to "Не восстанавливать")
            add("full" to "Полностью")
            if ("short_rest_recovery" in fields) add("partial" to "Частично")
        }
        ChooseRow("Короткий отдых",options,listOf(rest)) { if (it!=rest) change(shortRestChange(row,it)) }
    }
    val restKeys=when (rest) {
        "partial" -> listOf("short_rest_recovery","short_rest_recovery_level")
        "full" -> listOf("rollback_short_rest_level")
        else -> emptyList()
    }
    EntryFields(scope,(restKeys+"rollback_long_rest").mapNotNull { fields[it] },row,depth,branch,false,change)
    if ("dawn_recovery" in fields) {
        val dawn=row["dawn_recovery"].objectValue()
        val selected=dawn.text("mode").ifBlank { "none" }
        ChooseRow("На рассвете",listOf("none" to "Не восстанавливать","full" to "Полностью","roll" to "Бросок костей"),
            listOf(selected)) { value ->
            if (value!=selected) {
                val rule=buildJsonObject { put("mode",value);if(value=="roll") put("formula","1к3") }
                change(if(value=="none") JsonObject(row-"dawn_recovery") else JsonObject(row+("dawn_recovery" to rule)))
            }
        }
        if (selected=="roll") ShareLabeledField(dawn.text("formula"),{ value ->
            val rule=JsonObject(dawn+("formula" to JsonPrimitive(value)))
            change(JsonObject(row+("dawn_recovery" to rule)))
        },"Формула восстановления")
    }
}

@Composable
private fun InitialStock(row:JsonObject,change:(JsonObject)->Unit) {
    val initial=row["initial_charges"].objectValue()
    val mode=initial.text("mode")
    fun apply(rule:JsonObject)=change(JsonObject(row+("initial_charges" to rule)))
    ChooseRow("При получении",listOf("fixed" to "Заданное число","roll" to "Бросок костей"),listOf(mode)) { value ->
        if (value!=mode) apply(buildJsonObject {
            put("mode",value)
            if (value=="fixed") put("value",1) else put("formula","1к8+1")
        })
    }
    if (mode=="fixed") ShareLabeledField(initial.text("value"),{
        apply(JsonObject(initial+("value" to (numeric("int",it) ?: JsonNull))))
    },"Начальный запас · 0–100")
    if (mode=="roll") {
        val formula=initial.text("formula")
        ShareLabeledField(formula,{apply(JsonObject(initial+("formula" to JsonPrimitive(it))))},"Формула начального запаса")
        val range=remember(formula) { runCatching { chargeRange(formula) }.getOrNull() }
        if (range!=null) ShareHint("Запас · " + if (range.first==range.last) range.first.toString() else range.first.toString()+"–"+range.last)
    }
}

@Composable
internal fun StockLink(scope:FormScope,row:JsonObject,put:(JsonElement?)->Unit) {
    val options=itemStocks(scope.root)
    val id=row.text("resource_key")
    if (options.isEmpty()) ShareHint("Добавьте основной или отдельный ресурс.")
    else {
        val all=if (options.none { it.first==id } && id.isNotBlank()) options+ (id to "Недоступно · $id") else options
        ChooseRow("Ресурс",all,listOf(id)) { put(it.takeIf(String::isNotBlank)?.let(::JsonPrimitive)) }
    }
}

@Composable
internal fun LastChargeEditor(scope:FormScope,field:JsonObject,value:JsonElement?,depth:Int,branch:EntryBranch,put:(JsonElement?)->Unit) {
    var confirm by remember { mutableStateOf(false) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Проверка последнего заряда",Modifier.weight(1f))
        ShareSwitch(value is JsonObject,{enabled ->
            if (enabled) put(stockDefaults(rowDefaults(field.children()),scope.root)) else confirm=true
        })
    }
    if (value is JsonObject) {
        EntryFields(scope,field.children(),value,depth+1,branch.rows("last_charge",1).first()) { put(it) }
        ShareHint("При опасном результате магию теряет только этот экземпляр.")
    }
    if (confirm) ShareDialog(onDismissRequest={confirm=false},title={ShareHeading("Убрать проверку последнего заряда?")},
        confirmButton={ShareButton({confirm=false;put(null)},destructive=true){Text("Убрать")}},
        dismissButton={ShareTextButton({confirm=false}){Text("Отмена")}})
}

@Composable
internal fun ConsumableEffect(scope:FormScope,row:JsonObject,put:(JsonElement?)->Unit) {
    val id=row["spell"].referenceId() ?: return
    val current=row.text("spell_effect_key")
    val spell=rememberRequest(scope.library,scope.catalogue,id) {
        scope.library?.entries?.get(id) ?: scope.catalogue.item(id)
    }
    Loaded(spell) { item ->
        val options=item.data.objectRows("status_effects").mapNotNull { rule ->
            val key=rule.text("key").ifBlank { return@mapNotNull null }
            val effect=rule["effect"].referenceId()
            key to (effect?.let { scope.library?.entries?.get(it)?.name } ?: rule.text("condition").ifBlank { key })
        }.toMutableList()
        if (current.isNotBlank() && options.none { it.first==current }) options.add(current to "Недоступно · $current")
        if (options.isNotEmpty()) ChooseRow("Эффект заклинания",listOf("" to "По умолчанию")+options,listOf(current)) {
            put(it.takeIf(String::isNotBlank)?.let(::JsonPrimitive))
        }
    }
}
