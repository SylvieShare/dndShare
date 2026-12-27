package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun nextStep(data:JsonObject, section:String):Int? {
    val levels = data[section].arrayValue().mapNotNull { it.objectValue().text("level").toIntOrNull() }.toSet()
    val start = (data.text("level").toIntOrNull() ?: 1).coerceIn(1,20)
    val free = (start..20).filterNot { it in levels }
    return free.firstOrNull { it > (levels.maxOrNull() ?: 0) } ?: free.firstOrNull()
}

internal fun withoutUses(data:JsonObject) = JsonObject(data + ("scaling" to JsonArray(
    data["scaling"].arrayValue().map { if (it is JsonObject) JsonObject(it-"uses") else it }
)))

@Composable
internal fun ProgressionEditor(data:JsonObject, labels:Boolean, branch:EntryBranch, change:(JsonObject)->Unit) {
    val steps = data["scaling"].arrayValue()
    val custom = data["display_scaling"].arrayValue()
    val mandatory = data["max_use_scaling"] == JsonPrimitive(true)
    val hasUses = steps.any { it.objectValue()["uses"]?.let { v -> v != JsonNull } == true }
    val uses = mandatory || (branch.expanded["showUses"] ?: hasUses)
    val open = branch.expanded["scaling"] ?: (steps.isNotEmpty() || custom.isNotEmpty() || mandatory)
    ShareValueRow("Развитие с уровнем",if (open) "Свернуть" else "Открыть",filled=true,
        onClick={ branch.expanded["scaling"]=!open })
    if (!open) return
    var pending by remember { mutableStateOf<Pair<String,Int>?>(null) }
    fun set(section:String,rows:List<JsonElement>) = change(JsonObject(data + (section to JsonArray(rows))))
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Число использований",Modifier.weight(1f))
        ShareSwitch(uses,{ enabled ->
            if (!enabled && hasUses) pending = "uses" to -1
            else branch.expanded["showUses"] = enabled
        },enabled=!mandatory)
    }
    if (mandatory) ShareHint("Максимум использований берётся из этой таблицы.")
    ProgressionRows(data,"scaling",steps,uses,branch,{set("scaling",it)},{pending="scaling" to it})
    if (labels) {
        HorizontalDivider(color=Share.colors.border)
        val expanded = branch.expanded["display_scaling"] ?: custom.isNotEmpty()
        ShareValueRow("Свои подписи · " + custom.size,if (expanded) "Свернуть" else "Открыть",
            onClick={branch.expanded["display_scaling"]=!expanded})
        if (expanded) ProgressionRows(data,"display_scaling",custom,false,branch,
            {set("display_scaling",it)},{pending="display_scaling" to it})
    }
    pending?.let { (section,i) ->
        val all = section == "uses"
        ShareDialog(onDismissRequest={pending=null},title={ ShareHeading(if (all) "Убрать число использований?" else "Удалить строку?") },
            text={ Text(if (all) "Значения использований будут удалены со всех уровней." else "Изменение применится при сохранении записи.") },
            confirmButton={ ShareButton({
                if (all) {
                    branch.expanded["showUses"]=false
                    change(withoutUses(data))
                } else {
                    val rows = data[section].arrayValue()
                    branch.rows(section,rows.size).removeAt(i)
                    set(section,rows.filterIndexed { index,_ -> index!=i })
                }
                pending=null
            },destructive=true) { Text("Убрать") } },
            dismissButton={ ShareTextButton({pending=null}) { Text("Отмена") } })
    }
}

@Composable
private fun ProgressionRows(data:JsonObject, section:String, rows:List<JsonElement>, uses:Boolean,
    branch:EntryBranch, set:(List<JsonElement>)->Unit, remove:(Int)->Unit) {
    val captions = section == "display_scaling"
    val identities = branch.rows(section,rows.size)
    val count = uses && !captions
    if (rows.isNotEmpty()) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        heading("С уровня",1f)
        heading(if (captions) "Подпись" else "Значение",1.4f)
        if (count) heading("Использований",1.3f)
        Spacer(Modifier.width(44.dp))
    }
    for ((i,raw) in rows.withIndex()) key(identities[i]) {
        if (raw !is JsonObject) ShareHint("Строка сохранится без изменений.") else {
            fun update(field:String,value:JsonElement?) {
                val next = if (value==null) JsonObject(raw-field) else JsonObject(raw+(field to value))
                set(rows.toMutableList().apply { set(i,next) })
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                cell(raw,"level",1f,true,::update)
                cell(raw,if (captions) "label" else "value",1.4f,false,::update)
                if (count) cell(raw,"uses",1.3f,true,::update)
                ShareIconButton({ remove(i) },modifier=Modifier.width(44.dp)) {
                    Icon(painterResource(Res.drawable.lucide_trash),"Удалить строку " + (i+1),Modifier.size(18.dp),tint=Share.colors.danger)
                }
            }
            if (!captions) {
                val level = raw.text("level").toIntOrNull()
                val preview = level?.takeIf { it in 1..20 }?.let { abilityScalingLabel(data,it) }.orEmpty()
                var note by remember { mutableStateOf(raw.text("note").isNotBlank()) }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(if (preview.isBlank()) "" else "На листе · $preview",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                    ShareTextButton({ note=!note }) { Text(if (note) "Свернуть" else "Примечание") }
                }
                if (note) ShareLabeledField(raw.text("note"),{ update("note",it.takeIf(String::isNotBlank)?.let(::JsonPrimitive)) },"Примечание")
            }
        }
    }
    val level = nextStep(data,section)
    ShareSecondaryButton({
        if (level != null) set(rows + buildJsonObject { put("level",level) })
    },enabled=level!=null) { Text(if (captions) "+ Добавить подпись" else "+ Добавить изменение") }
}

@Composable
private fun RowScope.heading(label:String,weight:Float) {
    Text(label,Modifier.weight(weight),style=MaterialTheme.typography.labelSmall,color=Share.colors.muted)
}

@Composable
private fun RowScope.cell(row:JsonObject,field:String,weight:Float,number:Boolean,update:(String,JsonElement?)->Unit) {
    ShareField(row.text(field),{ update(field,if (number) numeric("int",it) else JsonPrimitive(it)) },
        Modifier.weight(weight),singleLine=true)
}
