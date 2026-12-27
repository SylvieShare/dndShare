package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun CompositeField(
    scope: FormScope, field: JsonObject, value: JsonElement?, label: String, depth: Int,
    parent: EntryBranch, put: (JsonElement?) -> Unit,
) {
    val name = field.text("key")
    val path = parent.childPath(name)
    val multiple = field.text("type") == "object_array"
    val required = field["required"] == JsonPrimitive(true)
    val fields = field.children()
    val keyName = if (multiple) rowKey(path,fields) else null
    val ordered = when (path) {
        "weapon_uses","weapon_uses.steps" -> fields
        "choices" -> fields.sortedBy { when (it.text("key")) {
            "text" -> 0
            "grant_spells" -> 2
            "casting_ability_choice_key","casting_ability","slotless","cast_level" -> 3
            "level" -> 4
            else -> 1
        } }
        "granted_spells" -> fields.sortedBy { it.text("key")!="spell" }
        else -> combatOrder(path,if (keyName == null) fields else fields.sortedBy { it.text("key") !in listOf("title","name","label") })
    }
    val members = if (multiple) value.arrayValue() else listOfNotNull(value as? JsonObject)
    val expanded = parent.expanded[name] ?: (required || members.isNotEmpty())
    var remove by remember { mutableStateOf<Int?>(null) }
    val suffix = if (multiple) " · " + members.size else ""
    ShareValueRow(label + suffix,if (expanded) "Свернуть" else "Открыть",filled=true,onClick={ parent.expanded[name]=!expanded })
    if (!expanded) return
    if (fields.isEmpty()) { ShareHint("Для группы нет описания полей. Данные не изменятся.");return }
    if (value != null && value != JsonNull && (if (multiple) value !is JsonArray else value !is JsonObject)) {
        ShareHint("Значение другого формата сохранится без изменений.")
        return
    }
    val rows = if (!multiple && members.isEmpty()) listOf(JsonObject(emptyMap())) else members
    val identities = parent.rows(name,rows.size)
    val rail = Share.colors.outline
    val error = if (multiple && value is JsonArray) repeatedIssue(path,fields,value) else null
    val duplicates = rows.mapNotNull { (it as? JsonObject)?.rowName() }.groupingBy { it }.eachCount()
    val noun = field.text("rowName").ifBlank { "Запись" }
    fun title(i: Int): String {
        val row = rows[i] as? JsonObject ?: return "$noun №" + (i+1)
        if (path=="choices" && row.text("text").isNotBlank()) return row.text("text")
        if (path=="granted_spells") {
            val id=row["spell"].referenceId()?.toString()
            if (id!=null) return scope.pickedNames[id] ?: scope.names[id] ?: "Заклинание №$id"
        }
        if (path=="weapon_uses.steps") return "Шаг " + (i+1) + " · " + row.text("title").ifBlank { "После атаки" }
        if (path=="roll_triggers" && row.rowName().isBlank()) {
            return fields.find { it.text("key")=="event" }?.option(row.text("event"))?.ifBlank { "Переброс" } ?: "Переброс"
        }
        if (path=="defenses") {
            val kind = fields.find { it.text("key")=="kind" }?.option(row.text("kind")).orEmpty()
            val id = row["damage_type"].referenceId()
            val dictionary = fields.find { it.text("key")=="damage_type" }?.dictionaryId()
            val damage = scope.library?.metadata?.suggests?.get(dictionary.toString())?.firstOrNull { it.id==id }?.value
                ?: scope.names["word:$dictionary:"+id]
            if (kind.isNotBlank()) return listOfNotNull(kind,damage).joinToString(" · ")
        }
        if (path == "derived_effects" && row.text("kind").isNotBlank()) {
            val kind = fields.find { it.text("key") == "kind" }?.option(row.text("kind"))
            if (!kind.isNullOrBlank()) return listOf(kind,row.text("label")).filter(String::isNotBlank).joinToString(" · ")
        }
        val title = row.rowName().ifBlank {
            val effect = row["effect"].referenceId()?.toString()
            if (effect == null) "" else scope.pickedNames[effect] ?: scope.names[effect].orEmpty()
        }
        if (title.isNotBlank() && (duplicates[title] ?: 0) > 1)
            return title + " · №" + (i+1)
        return title.ifBlank {
            row.text("level").takeIf { it.isNotBlank() }?.let { "Уровень $it" } ?: "$noun №" + (i+1)
        }
    }
    fun move(i:Int, target:Int) {
        val next = rows.toMutableList()
        next.add(target,next.removeAt(i))
        identities.add(target,identities.removeAt(i))
        put(JsonArray(next))
    }
    for ((i,raw) in rows.withIndex()) {
        val item = raw as? JsonObject
        if (item == null) { ShareHint("Строка №" + (i+1) + " сохранится без изменений.");continue }
        val branch = identities[i]
        key(branch) {
            val show = branch.open ?: (!multiple || branch.fresh || item.isEmpty())
            if (multiple) ShareValueRow(title(i),if (show) "Свернуть" else "Поля",onClick={ branch.open=!show })
            if (show) Column(Modifier.fillMaxWidth().drawBehind {
                drawLine(rail,Offset.Zero,Offset(0f,size.height),2.dp.toPx())
            }.padding(start=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                EntryFields(scope,ordered,item,depth+1,branch) { changed ->
                    val effectName = if (path.endsWith("status_effects") && item["effect"] != changed["effect"])
                        changed["effect"].referenceId()?.let { scope.pickedNames[it.toString()] } else null
                    val note = path=="sheet_widgets" && changed.text("kind")=="note"
                    val updated = if (note) changed else branch.update(item,changed,keyName,rows,i,effectName)
                    if (multiple) put(JsonArray(rows.toMutableList().apply { set(i,updated) }))
                    else put(updated)
                }
                if (path=="weapon_damage") DamagePreview(item)
                if (path=="roll_triggers") ShareHint(if (item.text("event")=="any")
                    "Переброс доступен после броска. Используется второй результат."
                    else "Предложить переброс при выпадении 1 на к20.")
                if ((multiple || !required) && i in members.indices) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        if (multiple && rows.size > 1) {
                            ShareTextButton({ move(i,i-1) },enabled=i>0) { Text("Выше") }
                            ShareTextButton({ move(i,i+1) },enabled=i<rows.lastIndex) { Text("Ниже") }
                        }
                        Spacer(Modifier.weight(1f))
                        ShareIconButton({ remove=i }) {
                            Icon(painterResource(Res.drawable.lucide_trash),"Удалить " + title(i),
                                Modifier.size(18.dp),tint=Share.colors.danger)
                        }
                    }
                }
            }
        }
    }
    if (error != null) Text(error,style=MaterialTheme.typography.bodySmall,color=Share.colors.danger)
    if (multiple) ShareSecondaryButton({
        identities.add(EntryBranch(path,fresh=true))
        val defaults=rowDefaults(fields,path)
        put(JsonArray(rows+if (path=="confirmed_uses" || path=="weapon_uses") stockDefaults(defaults,scope.root) else defaults))
    }) { Text(when(path) {
        "weapon_uses" -> "+ Добавить применение"
        "weapon_uses.steps" -> "+ Добавить шаг после атаки"
        else -> "+ Добавить"
    }) }
    remove?.let { index ->
        ShareDialog(onDismissRequest={ remove=null },title={ ShareHeading("Убрать запись?") },
            text={ Text(if (multiple) label + " · " + title(index) else label) },
            confirmButton={ ShareButton({
                identities.removeAt(index)
                put(if (multiple) JsonArray(rows.filterIndexed { i,_ -> i != index }) else null)
                remove=null
            },destructive=true) { Text("Убрать") } },
            dismissButton={ ShareTextButton({remove=null}) { Text("Отмена") } })
    }
}
