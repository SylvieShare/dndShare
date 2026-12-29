package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun toggleSelection(values: List<Long>, id: Long, limit: Int): List<Long> = when {
    id in values -> values - id
    limit == 1 -> listOf(id)
    values.size >= limit -> values
    else -> values + id
}

private fun nested(plan: LevelAdvancement, group: String, key: Long, value: JsonElement) =
    JsonObject(plan.input[group].objectValue() + (key.toString() to value))

@Composable
internal fun LevelFeatures(plan: LevelAdvancement, set: (String, JsonElement) -> Unit) {
    val evaluated = remember(plan) { runCatching { plan.preview }.getOrNull() }
    val parents = plan.selectionParents
    val additions = plan.newFeatures + parents.flatMap { plan.selected(it) } +
        listOfNotNull(plan.feat.takeIf { plan.hasAsi && plan.input.text("asiMode") == "feat" })
    if (additions.isNotEmpty() || parents.isNotEmpty()) ShareHeading("Способности и черты")
    for (parent in parents) {
        if (evaluated == null) {
            ShareHint("Завершите выбор класса и подкласса, чтобы увидеть наборы способностей.")
            continue
        }
        val menu = remember(plan, parent, evaluated) { plan.selectionMenu(parent, evaluated) }
        val count = menu.count
        val chosen = menu.selected
        if (count < 1 && chosen.isEmpty()) continue
        ChooseRow(parent.name + " · ${chosen.size}/$count",
            menu.options.map { it.id.toString() to it.name },
            chosen.map(Long::toString), menu.unavailable) { id ->
            val selected = toggleSelection(chosen, id.toLong(), count)
            set("selections", nested(plan, "selections", parent.id, JsonArray(selected.map(::JsonPrimitive))))
        }
        if (selectedAbilityEntries(plan.sheet, parent.id, plan.references).isNotEmpty())
            ShareHint("Осталось замен · ${menu.remainingReplacements}")
    }
    for (feature in additions.distinctBy { it.id }) {
        var description by remember(feature.id) { mutableStateOf(false) }
        val text = feature.data.text("desc").ifBlank { feature.data.text("description") }
        ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised) {
            Row {
                Text(feature.name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                if (text.isNotBlank()) ShareTextButton({ description = !description }) {
                    Text(if (description) "Свернуть" else "Подробнее")
                }
            }
            if (description) RichDescription(text)
            FeatureChoices(feature,plan.choices(feature),plan.items,plan.metadata,
                plan.sheet.takeIf { feature.typeId==7L },plan.references) { next ->
                set("choices", nested(plan, "choices", feature.id, next))
            }
        }
    }
}

@Composable
internal fun LevelSpells(plan: LevelAdvancement, set: (String, JsonElement) -> Unit) {
    val selection=plan.magic
    val grants=remember(plan) { runCatching { plan.newSpellGrants }.getOrDefault(emptyList()) }
    if (grants.isNotEmpty()) {
        ShareHeading("Дарованные заклинания")
        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised) {
            for (grant in grants) {
                val spell=plan.items[grant.referenceId()]
                val source=grant["source"].objectValue().text("label")
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    if (spell?.iconImageUrl!=null) Artwork(spell.iconImageUrl,spell.name,Modifier.size(32.dp),handbook=true,fit=true)
                    Column(Modifier.weight(1f)) {
                        Text(spell?.name ?: "Заклинание №"+grant.text("id"),fontWeight=FontWeight.SemiBold)
                        if (source.isNotBlank()) ShareHint(source)
                    }
                }
            }
        }
    }
    val rules=selection.rules ?: return
    ShareHeading("Магия")
    ShareHint(when (rules.mode) {
        "spellbook" -> "Книга заклинаний"
        "prepared" -> "Подготовленные заклинания"
        else -> "Известные заклинания"
    } + " · доступный круг "+selection.maxCircle)
    val ids=selection.selected
    val entries=remember(plan.items) {
        plan.items.values.filter { it.typeId==5L }.sortedWith(compareBy<CatalogueItem> {
            it.data["lvl"].number(-1)
        }.thenBy { it.name })
    }
    fun name(id:Long)=plan.references[id]?.name ?: "Заклинание №$id"
    fun update(next:List<Long>)=set("spells",JsonArray(next.map(::JsonPrimitive)))
    fun replace(index:Int,id:Long)=update(ids.toMutableList().apply { set(index,id) })
    fun options(cantrips:Boolean,replacing:Long?=null)=entries.asSequence()
        .filter { (selection.circle(it.id)==0)==cantrips && selection.eligibility(it,replacing=replacing).isEmpty() }
        .map { it.id.toString() to (if (cantrips) it.name else selection.circle(it.id).toString()+" · "+it.name) }.toList()
    for (cantrips in listOf(true,false)) {
        val remaining=selection.remaining(cantrips)
        val label=if (cantrips) "Заговоры" else "Заклинания"
        if (remaining==0) continue
        val rows=remember(selection,cantrips) { options(cantrips) }
        if (rows.isNotEmpty()) ChooseRow(label+(remaining?.let { " · осталось $it" } ?: ""),rows,emptyList()) {
            update(ids+it.toLong())
        }
    }
    var replacing by remember(plan) { mutableStateOf<Int?>(null) }
    for ((index,id) in ids.withIndex()) {
        val original=selection.original.getOrNull(index)
        when {
            original==null -> ShareValueRow(name(id),"Убрать",filled=true,onClick={ update(ids-id) })
            original!=id -> ShareValueRow(name(original)+" → "+name(id),"Отменить замену",filled=true,
                onClick={ replace(index,original) })
            selection.canReplace(index) -> {
                ShareValueRow(name(id),if (replacing==index) "Свернуть" else "Заменить",filled=true,
                    onClick={ replacing=if (replacing==index) null else index })
                if (replacing==index) {
                    val rows=remember(selection,id) { options(false,id) }
                    if (rows.isEmpty()) ShareHint("Нет доступных заклинаний для замены.")
                    else ChooseRow("Вместо «"+name(id)+"»",rows,emptyList()) { replace(index,it.toLong()) }
                }
            }
            else -> ShareValueRow(name(id),if (selection.circle(id)==0) "Заговор" else "Известно")
        }
    }
    if (selection.counted.isNotEmpty()) ShareHint("Учитываются в лимите: "+selection.counted.joinToString { name(it) })
}
