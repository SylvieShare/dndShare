package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal val weaponGroups=mapOf(
    "weapon_bonus_transfer" to "Перенос бонуса оружия в КД",
    "selected_target" to "Выбранная цель",
    "selected_target.damage" to "Добавлять урон по цели",
    "weapon_uses.steps.save" to "Спасбросок",
    "weapon_uses.steps.area" to "Область — линия",
)

internal fun weaponPropertyIssue(data:JsonObject):String? {
    val weapon=data["weapon"] as? JsonObject
    if (data["weapon_bonus_transfer"] is JsonObject && weapon?.get("magic_bonus").number() !in 1..3)
        return "Перенос в КД · задайте магический бонус оружия от +1 до +3."
    val target=data["selected_target"] as? JsonObject
    if (target!=null) {
        if (weapon==null) return "Для выбранной цели укажите оружейную основу."
        selectedTargetIssue(target)?.let { return it }
    }
    val stocks=itemStocks(data).map { it.first }.toSet()
    val keys=mutableSetOf<String>()
    for ((i,rule) in data.objectRows("weapon_uses").withIndex()) {
        val label="Применение оружия №" + (i+1) + " · "
        weaponUseIssue(rule)?.let { return label+it }
        if (!keys.add(rule.text("key"))) return label+"ключ уже используется."
        if (rule["resource_cost"].number()>0 && rule.text("resource_key") !in stocks)
            return label+"выберите ресурс или отключите расход."
    }
    return null
}

internal fun weaponGroupDefaults(path:String,fields:List<JsonObject>):JsonObject {
    val defaults=rowDefaults(fields,path)
    return when(path) {
        "weapon_uses.steps.save" -> JsonObject(mapOf("ability" to JsonPrimitive(2),"dc" to JsonPrimitive(13),
            "half" to JsonPrimitive(true))+defaults)
        "weapon_uses.steps.area" -> JsonObject(mapOf("shape" to JsonPrimitive("line"),"width_ft" to JsonPrimitive(5))+defaults)
        else -> defaults
    }
}

internal fun weaponCost(row:JsonObject,owner:JsonObject,paid:Boolean):JsonObject {
    val next=JsonObject((row-"resource_key")+("resource_cost" to JsonPrimitive(if (paid) 1 else 0)))
    return if (paid) stockDefaults(next,owner) else next
}

@Composable
internal fun WeaponCostField(scope:FormScope,row:JsonObject,change:(JsonObject)->Unit) {
    val paid=row["resource_cost"].number(-1)!=0
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text("Расходовать ресурс",Modifier.weight(1f))
        ShareSwitch(paid,{change(weaponCost(row,scope.root,it))})
    }
    if (paid) {
        ShareLabeledField(row.text("resource_cost"),{ value ->
            change(JsonObject(row+("resource_cost" to (numeric("int",value) ?: JsonNull))))
        },"Стоимость применения")
        ShareHint("Заряды списываются один раз при первом броске, даже при промахе.")
    }
}

@Composable
internal fun WeaponGroup(scope:FormScope,field:JsonObject,value:JsonElement?,depth:Int,
    branch:EntryBranch,put:(JsonElement?)->Unit) {
    val name=field.text("key")
    val path=branch.childPath(name)
    val title=weaponGroups.getValue(path)
    val fields=field.children()
    var confirm by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f))
        ShareSwitch(value is JsonObject,{enabled ->
            if (enabled) put(weaponGroupDefaults(path,fields)) else confirm=true
        })
    }
    if (value is JsonObject) {
        when (path) {
            "weapon_bonus_transfer" -> {
                val max=scope.root["weapon"].objectValue()["magic_bonus"].number()
                if (max in 1..3) ShareHint("До +$max к КД. Каждый пункт уменьшает бонус к атаке и урону на 1.")
                else ShareHint("Задайте бонус от +1 до +3 в оружейной основе.")
            }
            "weapon_uses.steps.area" -> ShareHint("Длина линии равна дистанции применения.")
            "weapon_uses.steps.save" -> ShareHint("Критическое попадание по другой цели не удваивает этот урон.")
            "selected_target" -> ShareHint("Цель и срок действия сохраняются отдельно для каждого экземпляра оружия.")
        }
        EntryFields(scope,fields,value,depth+1,branch.rows(name,1).first()) { put(it) }
    }
    if (confirm) ShareDialog(onDismissRequest={confirm=false},title={ShareHeading("Убрать настройку?")},
        text={Text(title)},confirmButton={ShareButton({
            branch.rows(name,0)
            put(null)
            confirm=false
        },destructive=true){ Text("Убрать") }},
        dismissButton={ShareTextButton({confirm=false}){Text("Отмена")}})
}
