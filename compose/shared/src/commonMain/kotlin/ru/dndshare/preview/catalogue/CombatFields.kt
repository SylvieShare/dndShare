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

private val damageOrder = listOf("label","key","condition","attack_mode","requires_damage_key","weapon_kind","damage_type",
    "dice","dice_count","dice_count_level_divisor","dice_count_rounding","double_on_critical","once_per_turn",
    "uses_resource","resource_key","resource_units_max","resource_cost","level")

internal fun combatOrder(path:String,fields:List<JsonObject>):List<JsonObject> {
    val order = when (path) {
        "weapon_damage" -> damageOrder
        "sheet_widgets" -> listOf("title","kind","key","value_source","weapon_damage_key","value","status_effect_key",
            "description","details","tone","resource_key","inactive_label","active_label","priority","level")
        "defenses" -> listOf("kind","damage_type","level")
        "roll_triggers" -> listOf("event","scopes","label","use_key","level")
        else -> return fields
    }
    return fields.sortedBy { order.indexOf(it.text("key")).takeIf { i -> i>=0 } ?: order.size }
}

private val links = mapOf(
    "weapon_damage.requires_damage_key" to ("weapon_damage" to "Требует другого правила"),
    "weapon_damage.resource_key" to ("use_resources" to "Ресурс удара"),
    "sheet_widgets.resource_key" to ("use_resources" to "Ресурс на панели"),
    "sheet_widgets.weapon_damage_key" to ("weapon_damage" to "Правило урона"),
    "sheet_widgets.status_effect_key" to ("status_effects" to "Связанный эффект"),
    "roll_triggers.use_key" to ("confirmed_uses" to "Расход при перебросе"),
    "status_effects.weapon_damage_key" to ("weapon_damage" to "Связанный урон"),
)
internal val combatControls = links.keys + setOf("weapon_damage.dice","defenses.damage_type","weapon_damage.damage_type","weapon_damage.uses_resource",
    "weapon_damage.resource_units_max","roll_triggers.scopes","roll_adjustments.minimum_proficiency_rank")

@Composable
private fun DamagePicker(scope: FormScope,row:JsonObject,change:(JsonObject)->Unit) {
    DieChooser(row.text("dice")) { change(JsonObject(row+("dice" to JsonPrimitive(it)))) }
    val scaled = row.scaledDamage()
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Рост числа костей с уровнем",Modifier.weight(1f))
        ShareSwitch(scaled,{change(damageMode(row,it))})
    }
    if (scaled) {
        val root = scope.root
        val id = root["level_class_id"].referenceId()?.toString()
        val source = when (root.text("level_source")) {
            "class" -> if (id==null) "Выберите класс" else scope.pickedNames[id] ?: scope.names[id] ?: "Класс №$id"
            "character" -> "Общий уровень персонажа"
            else -> "По привязке способности"
        }
        ShareHint(source)
    }
}

@Composable
internal fun DamagePreview(row:JsonObject) {
    val die = row.text("dice").replaceFirst("d","к")
    if (die.isEmpty()) return
    val steps = damageSteps(row)
    if (steps.isEmpty()) return
    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        for ((level,count) in steps) Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Ур. $level  ",color=Share.colors.muted,style=MaterialTheme.typography.labelSmall)
            Text("$count$die",color=Share.colors.highlight,style=MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
internal fun CombatControl(scope:FormScope,path:String,field:JsonObject,row:JsonObject,change:(JsonObject)->Unit) {
    val name = path.substringAfterLast('.')
    fun set(value:JsonElement?) = change(changedField(row,scope.typeId,path,value))
    val current = row.text(name)
    when (path) {
        "weapon_damage.dice" -> DamagePicker(scope,row,change)
        "defenses.damage_type","weapon_damage.damage_type" -> {
            val required = path.startsWith("defenses.")
            val dictionary = field.dictionaryId() ?: return
            val words = rememberRequest(scope.library,scope.catalogue,dictionary) {
                scope.library?.metadata?.suggests?.get(dictionary.toString()) ?: scope.catalogue.dictionary(dictionary)
            }
            Loaded(words) { list ->
                val id = row[name].referenceId()?.toString().orEmpty()
                val choices = list.map { it.id.toString() to it.value }.toMutableList()
                if (id.isNotBlank() && choices.none { it.first == id })
                    choices.add(id to (scope.names["word:$dictionary:"+id] ?: "Недоступно · $id"))
                if (!required) choices.add(0,"" to "Как у оружия")
                ChooseRow("Тип урона",choices,listOf(id)) { key -> set(key.toLongOrNull()?.let(::JsonPrimitive)) }
            }
        }
        "weapon_damage.uses_resource" -> Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Расходовать ресурс",Modifier.weight(1f))
            ShareSwitch(row.spendsDamage(),{set(JsonPrimitive(it))})
        }
        "weapon_damage.resource_units_max" -> {
            val active = row[name]?.let { it!=JsonNull } == true
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Выбирать количество ячеек",Modifier.weight(1f))
                ShareSwitch(active,{set(if (it) JsonPrimitive(3) else null)})
            }
            if (active) ShareLabeledField(current,{set(numeric("int",it) ?: JsonPrimitive(""))},"Максимум ячеек · 2–20")
        }
        "roll_triggers.scopes" -> {
            val values = row[name].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val options = mapOf("ability_check" to "Проверки","saving_throw" to "Спасброски","attack" to "Атаки","initiative" to "Инициатива")
            ShareHint("Какие броски · без выбора подходят все")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                for (id in (options.keys + values)) ShareChip(id in values,{
                    val next = if (id in values) values-id else values+id
                    set(JsonArray(next.map(::JsonPrimitive)))
                }) { Text(options[id] ?: id) }
            }
        }
        "roll_adjustments.minimum_proficiency_rank" -> ChooseRow("Условие владения",
            listOf("0" to "Не требуется","1" to "Владение или компетентность","2" to "Компетентность"),
            listOf(current.ifBlank { "0" })) { set(JsonPrimitive(it.toInt())) }
        "sheet_widgets.key" -> {
            var open by remember { mutableStateOf(false) }
            ShareValueRow("Дополнить панель",current.ifBlank { "Выбрать" },filled=true,onClick={open=true})
            if (open) RulePicker(scope,"widget","Дополнить панель",{open=false}) {
                set(JsonPrimitive(it.key))
                open=false
            }
        }
        else -> {
            val (bucket,label) = links.getValue(path)
            val choices = scope.root.objectRows(bucket).filter {
                it.text("key").isNotBlank() && (name!="requires_damage_key" || it.text("key")!=row.text("key")) &&
                    (bucket!="status_effects" || it.text("target")!="other")
            }.map { option ->
                val key = option.text("key")
                val id = option["effect"].referenceId()?.toString()
                key to option.rowName().ifBlank { id?.let { scope.pickedNames[it] ?: scope.names[it] } ?: key }
            }.toMutableList()
            if (choices.isEmpty() && current.isEmpty()) {
                when {
                    path=="sheet_widgets.status_effect_key" -> ShareHint("Добавьте связанный эффект для персонажа.")
                    path=="sheet_widgets.weapon_damage_key" -> ShareHint("Добавьте правило дополнительного урона.")
                    path=="weapon_damage.resource_key" -> ShareHint("Используется основной ресурс.")
                }
                return
            }
            if (current.isNotBlank() && choices.none { it.first==current }) choices.add(current to "Недоступно · $current")
            val empty = when (name) {
                "resource_key" -> "Основной ресурс"
                "requires_damage_key" -> "Независимый"
                "use_key" -> "Без расхода"
                else -> "Не выбрано"
            }
            choices.add(0,"" to empty)
            ChooseRow(label,choices,listOf(current)) { set(it.takeIf(String::isNotEmpty)?.let(::JsonPrimitive)) }
        }
    }
}

@Composable
internal fun DieChooser(die:String,choose:(String)->Unit) {
    ShareHint("Кость урона")
    FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        for (sides in weaponDamageSides) {
            val value = "d$sides"
            ShareChip(die == value,{ choose(value) }) {
                SystemDie(sides,28.dp)
            }
        }
    }
}
