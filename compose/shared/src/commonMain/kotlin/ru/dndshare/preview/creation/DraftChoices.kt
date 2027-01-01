package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.Library
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private data class ChoiceRow(
    val value: String,
    val name: String,
    val item: CatalogueItem?,
    val image: String?,
    val description: String,
    val spell: SpellPresentation?,
    val school: String,
    val blocked: String?,
    val pending: String?,
    val skill: SkillPreview? = null,
    val grantedAt: Int? = null,
    val sourceLabel: String = "",
) {
    val feat = item?.takeIf { it.typeId == 7L }?.featSummary()
    val subtitle = spell?.let {
        val circle = item?.data?.get("lvl").number(-1)
        val label = if (grantedAt != null && circle > 0) "$circle-й круг" else it.level
        listOf(label, school).filter(String::isNotBlank).joinToString(" · ")
    } ?: feat?.requirements.orEmpty()
    val timing = spell?.let { listOf(it.time, it.range).filter(String::isNotBlank).joinToString(" · ") }.orEmpty()
    val searchable = listOf(name, item?.nameEn.orEmpty(), school, timing).joinToString(" ")
    val canInspect = skill != null || item != null || description.isNotBlank()
}

private fun option(ctx: CreationContext, choice: CreationChoice, value: String, name: String): ChoiceRow {
    val id = value.toLongOrNull()
    val item = if (choice.itemOptions) ctx.items[id] else null
    val dictionary = choice.dictionary ?: choice.dictionaries[value.substringBefore(':')]
    val suggestId = value.substringAfter(':').toLongOrNull()
    val suggest = dictionary?.let { ctx.metadata.suggests[it]?.find { row -> row.id == suggestId } }
    val spell = item?.takeIf { it.typeId == 5L }?.let { spellPresentation(it.data) }
    val school = item?.data?.get("schoolId").referenceId()?.let { ctx.label("7", it) }.orEmpty()
        .ifBlank { item?.data?.text("school").orEmpty() }
    val description = spell?.description ?: item?.data?.let { it.text("description").ifBlank { it.text("desc") } }
        ?: suggest?.desc.orEmpty()
    return ChoiceRow(value, name, item, item?.iconImageUrl ?: suggest?.iconImageUrl, description, spell, school,
        choice.invalidOptions[value], choice.pendingRequirements[value],
        sourceLabel = if (dictionary == "5" && choice.dictionaries.isNotEmpty()) "Инструмент" else "")
}

@Composable
internal fun GrantedSpells(
    ctx: CreationContext, spells: List<CatalogueItem>, levels: Map<Long, Int> = emptyMap(),
) {
    if (spells.isEmpty()) return
    val title = if (levels.isEmpty()) "Дарованные заклинания" else "Заклинания происхождения"
    val grant = CreationChoice("granted", title, 0, emptyList(), itemOptions = true)
    var inspected by rememberSaveable { mutableStateOf<Long?>(null) }
    ShareSection(grant.title) {
        if (levels.isEmpty()) ShareHint("Эти заклинания не занимают места в списке выбора.")
        for (spell in spells) key(spell.id) {
            val row = option(ctx, grant, spell.id.toString(), spell.name).copy(grantedAt = levels[spell.id])
            val open = { inspected = spell.id }
            ChoiceTile(row, false, true, Modifier.fillMaxWidth(), open, open)
            if (inspected == spell.id) ChoiceDetails(ctx, row) { inspected = null }
        }
    }
}

@Composable
internal fun DraftChoices(ctx: CreationContext, step: Int, change: (CreationDraft) -> Unit) {
    val choices = remember(ctx, step) {
        val fields = creationChoices(ctx, step)
        if (step == 3) fields.filterNot { it in ctx.backgroundGrants.choices } else fields
    }
    val children = choices.filter { it.sourceItem != null }.groupBy { it.key.substringBefore('|') }
    val skills = remember(ctx, choices) {
        if (choices.any { it.dictionary == "15" || "15" in it.dictionaries.values }) ctx.skillPreviews() else emptyMap()
    }
    val grouped = choices.filter { it.key == "feats" || it.key == "originFeat" }
        .flatMap { parent -> ctx.picked(parent.key).map { parent.childPrefix(it) } }.toSet()
    for (choice in choices) key(choice.key) {
        if (choice.sourceItem == null || choice.key.substringBefore('|') !in grouped) {
            var edit by remember { mutableStateOf<FeatChoiceDraft?>(null) }
            val feat = choice.key == "feats" || choice.key == "originFeat"
            // Capture this revision of the draft even if a sibling choice alone changed.
            ChoiceSection(ctx, choice, skills) { value ->
                val next = pickCreationChoice(ctx, choice.key, value, choice.count)
                if (feat && value !in ctx.picked(choice.key) && value in next.choices[choice.key].orEmpty()) {
                    val fields = nestedChoices(ctx.copy(draft = next), step, choice.childPrefix(value))
                    if (fields.isNotEmpty()) {
                        edit = choice.editFeat(value, next)
                        return@ChoiceSection
                    }
                }
                change(next)
            }
            if (feat) {
                for (id in ctx.picked(choice.key)) {
                    val fields = children[choice.childPrefix(id)].orEmpty()
                    if (fields.isEmpty()) continue
                    val summary = fields.flatMap { field ->
                        field.options.filter { it.first in ctx.picked(field.key) }.map { it.second }
                    }.joinToString()
                    val issue = fields.firstNotNullOfOrNull { it.issue(ctx) }
                    ShareValueRow(ctx.items[id.toLongOrNull()]?.name ?: choice.title,
                        issue ?: summary, filled = true, onClick = { edit = choice.editFeat(id, ctx.draft) }) {
                        Icon(painterResource(Res.drawable.lucide_pencil), "Настроить черту", Modifier.padding(start = 8.dp).size(17.dp))
                    }
                }
                edit?.let { pending ->
                    val id = pending.id
                    val temp = remember(pending, ctx, choice, step) {
                        ctx.editingFeat(choice, pending)?.retainOfferedFields(step, choice.childPrefix(id))
                    }
                    val fields = remember(temp) {
                        if (temp == null) emptyList() else nestedChoices(temp, step, choice.childPrefix(id))
                    }
                    val ready = temp != null && fields.isNotEmpty() && fields.all { it.issue(temp) == null }
                    FormDialog(onDismissRequest = { edit = null }, scrollable = true,
                        title = { ShareHeading(ctx.items[id.toLongOrNull()]?.name ?: choice.title) },
                        dismissButton = { ShareTextButton({ edit = null }) { Text("Отмена") } },
                        confirmButton = { ShareButton({ temp?.let { change(it.draft) }; edit = null }, enabled = ready) { Text("Применить") } },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (temp == null || fields.isEmpty()) ShareHint("Справочник обновлён. Закройте окно и выберите доступную черту.")
                                else for (field in fields) key(field.key) {
                                    ChoiceSection(temp, field) { value ->
                                        edit = choice.editFeat(id, pickCreationChoice(temp, field.key, value, field.count))
                                    }
                                }
                            }
                        })
                }
            }
        }
    }
}

internal fun CreationChoice.childPrefix(value: String) = if (key == "originFeat") "origin:$value" else value

/** A dialog owns only the fields of its feat, never a copy of the whole wizard. */
internal data class FeatChoiceDraft(val id: String, val fields: Map<String,List<String>>)

internal fun CreationChoice.editFeat(id: String, draft: CreationDraft): FeatChoiceDraft {
    val prefix = childPrefix(id) + "|"
    return FeatChoiceDraft(id, draft.choices.filterKeys { it.startsWith(prefix) })
}

internal fun CreationContext.editingFeat(choice: CreationChoice, edit: FeatChoiceDraft): CreationContext? {
    val id = edit.id
    if (choice.options.none { it.first == id } || id in choice.invalidOptions) return null
    val current = if (id in picked(choice.key)) draft else pickCreationChoice(this, choice.key, id, choice.count)
    if (id !in current.choices[choice.key].orEmpty()) return null
    val prefix = choice.childPrefix(id) + "|"
    val updated = current.choices.filterKeys { !it.startsWith(prefix) } + edit.fields.filterKeys { it.startsWith(prefix) }
    return copy(draft = current.copy(choices = updated))
}

// A catalogue update can retire an entire field or just one of its options.
private fun CreationContext.retainOfferedFields(step: Int, prefix: String): CreationContext {
    val offered = nestedChoices(this, step, prefix).associateBy { it.key }
    val selections = draft.choices.toMutableMap()
    for ((key, values) in draft.choices) {
        if (!key.startsWith("$prefix|")) continue
        val field = offered[key]
        val valid = values.filter { value -> field != null && field.options.any { it.first == value } }
        if (valid.isEmpty()) selections.remove(key) else selections[key] = valid
    }
    return if (selections == draft.choices) this else copy(draft = draft.copy(choices = selections))
}

private fun nestedChoices(ctx: CreationContext, step: Int, prefix: String) =
    creationChoices(ctx, step).filter { it.sourceItem != null && it.key.substringBefore('|') == prefix }

@Composable
private fun ChoiceSection(
    ctx: CreationContext, choice: CreationChoice, skills: Map<Long, SkillPreview> = emptyMap(), pick: (String) -> Unit,
) {
    val selected = ctx.picked(choice.key)
    val rows = remember(choice, ctx.allItems, ctx.metadata, skills) {
        choice.options.map { (id, name) ->
            val row = option(ctx, choice, id, name)
            if (choice.dictionary == "15" || choice.dictionaries[id.substringBefore(':')] == "15")
                row.copy(skill = skills[id.substringAfter(':').toLongOrNull()]) else row
        }
    }
    ShareSection(choice.title + " · " + selected.size + " / " + choice.count) {
        for (id in selected.filter { id -> rows.none { it.value == id } }) {
            ShareTextButton({ pick(id) }) {
                Text("Убрать недоступный выбор · " + (ctx.items[id.toLongOrNull()]?.name ?: id))
            }
        }
        if (choice.waitingForChoice) ShareHint("Сначала сделайте предыдущий выбор.")
        else if (choice.requiresTraining && rows.isEmpty()) ShareHint("Сначала выберите владения.")
        else {
            val schools = ctx.startingMagic?.rules?.takeIf { choice.key == "spells1" && it.allowedSchools.isNotEmpty() }
            if (schools != null) {
                val names = schools.allowedSchools.mapNotNull { ctx.label("7", it).ifBlank { null } }
                val outside = selected.count { id ->
                    ctx.items[id.toLongOrNull()]?.data?.get("schoolId").referenceId() !in schools.allowedSchools
                }
                if (names.isNotEmpty()) ShareHint("Основные школы · " + names.joinToString())
                ShareHint("Вне основных школ · $outside / " + schools.unrestricted)
            }
            ChoiceGrid(ctx, rows, selected, choice.count, choice.itemOptions, pick, schools != null)
        }
    }
}

@Composable
private fun ChoiceGrid(ctx: CreationContext, rows: List<ChoiceRow>, selected: List<String>, count: Int, items: Boolean, pick: (String) -> Unit, schoolLimit: Boolean = false) {
    var query by rememberSaveable { mutableStateOf("") }
    var school by rememberSaveable { mutableStateOf("") }
    var availableOnly by rememberSaveable { mutableStateOf(false) }
    var inspected by rememberSaveable { mutableStateOf<String?>(null) }
    val schools = remember(rows) { rows.map { it.school }.filter(String::isNotBlank).distinct().sorted() }
    val filter = school.takeIf { it in schools }.orEmpty()
    if (rows.size > 10 || query.isNotEmpty()) SearchField(query, "Поиск по названию") { query = it }
    if (schools.size > 1 || filter.isNotBlank()) {
        ChooseRow("Школа", listOf("" to "Все школы") + schools.map { it to it }, listOf(filter)) { school = it }
    }
    val hasRestrictions = schoolLimit || rows.any { it.blocked != null || it.pending != null }
    if (hasRestrictions) ShareChip(availableOnly, { availableOnly = !availableOnly }) { Text("Только доступные сейчас") }
    val visible = rows.filter { row ->
        row.value in selected || (row.searchable.contains(query.trim(), true) &&
            (filter.isBlank() || row.school == filter) &&
            (!availableOnly || (row.blocked == null && row.pending == null)))
    }
    if (visible.isEmpty()) ShareHint(if (rows.isEmpty()) "Нет подходящих вариантов" else "Ничего не найдено")
    val limit = if (items) 8 else 18
    var all by rememberSaveable(query, filter, availableOnly) { mutableStateOf(false) }
    val shown = visible.filterIndexed { index, row -> all || index < limit || row.value in selected }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / if (items) 290 else 230).toInt().coerceIn(1, 3)
        val width = (maxWidth - 8.dp * (columns - 1)) / columns
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in shown) key(row.value) {
                val picked = row.value in selected
                val enabled = picked || (row.blocked == null && (selected.size < count || (count == 1 && row.spell == null)))
                val display = if (schoolLimit && !picked) row.copy(blocked = null) else row
                ChoiceTile(display, picked, enabled, Modifier.width(width), { pick(row.value) }, { inspected = row.value })
            }
        }
    }
    if (visible.size > limit) ShareTextButton({ all = !all }) {
        Text(if (all) "Свернуть" else "Показать все · " + visible.size)
    }
    rows.find { it.value == inspected }?.let { ChoiceDetails(ctx, it) { inspected = null } }
}

@Composable
private fun ChoiceTile(
    row: ChoiceRow, picked: Boolean, enabled: Boolean, modifier: Modifier, pick: () -> Unit, inspect: () -> Unit,
) {
    ShareTile(modifier, color = if (picked) Share.colors.selection else Share.colors.raised, selected = picked,
        padding = PaddingValues(horizontal = 10.dp, vertical = 7.dp), onClick = if (enabled) pick else null) {
        Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (row.image != null) Artwork(row.image, row.name, Modifier.size(if (row.spell == null) 34.dp else 42.dp),
                handbook = true, fit = true)
            else if (row.feat != null) Icon(painterResource(Res.drawable.lucide_sparkles), null, Modifier.size(21.dp), tint = Share.colors.warning)
            else if (row.spell != null) Icon(painterResource(Res.drawable.lucide_sparkles), null, Modifier.size(26.dp),
                tint = Share.colors.highlight)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                row.grantedAt?.let { level ->
                    Text("С $level-го уровня", color = Share.colors.highlight, fontSize = 12.sp,
                        lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(row.name, color = if (enabled) Share.colors.text else Share.colors.muted,
                    fontWeight = if (row.spell != null || picked) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 14.sp, lineHeight = 18.sp)
                if (row.sourceLabel.isNotEmpty()) ShareHint(row.sourceLabel)
                row.skill?.let { skill ->
                    val rank = when (skill.rank) { 2 -> " · Компетентность"; 1 -> " · Владение"; else -> "" }
                    Text(skill.ability + rank, color = Share.colors.secondary, fontSize = 12.sp, lineHeight = 16.sp)
                }
                if (row.subtitle.isNotBlank()) Text(row.subtitle, color = Share.colors.highlight, fontSize = 12.sp, lineHeight = 16.sp)
                if (row.timing.isNotBlank()) Text(row.timing, color = Share.colors.secondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
            row.skill?.let { skill ->
                Text(signed(skill.modifier), fontWeight = FontWeight.Bold,
                    color = if (skill.rank > 0) Share.colors.highlight else Share.colors.secondary)
            }
            row.feat?.markers?.takeIf(String::isNotBlank)?.let {
                Text(it, color = Share.colors.warning, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (picked) Icon(painterResource(Res.drawable.lucide_circle_check), "Выбрано", Modifier.size(19.dp), Share.colors.highlight)
            if (row.canInspect) ShareIconButton(inspect, Modifier.size(36.dp)) {
                Icon(painterResource(Res.drawable.lucide_book_open), "Описание · " + row.name, Modifier.size(18.dp))
            }
        }
        if (row.blocked != null) Text(row.blocked, color = Share.colors.danger, fontSize = 13.sp, lineHeight = 17.sp)
        if (row.pending != null) Text("К завершению потребуется · " + row.pending,
            color = Share.colors.warning, fontSize = 13.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun ChoiceDetails(ctx: CreationContext, row: ChoiceRow, close: () -> Unit) {
    if (row.item != null && row.skill == null) {
        InspectWizardItem(row.item, Library(ctx.metadata, ctx.items), close)
        return
    }
    FormDialog(onDismissRequest = close, scrollable = true, title = { ShareHeading(row.name) },
        confirmButton = { ShareTextButton(close) { Text("Закрыть") } }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                row.item?.coverImageUrl?.let { Artwork(it, row.name, Modifier.fillMaxWidth().aspectRatio(2.2f), handbook = true) }
                row.skill?.let { skill ->
                    ShareValueRow("Модификатор · " + skill.ability, signed(skill.abilityBonus))
                    for ((source, bonus) in skill.breakdown()) ShareValueRow(source, signed(bonus))
                    ShareValueRow("Итого", signed(skill.modifier), filled = true)
                    if (skill.grants.distinctBy { it.rank }.size < skill.grants.size)
                        ShareHint("Повторное владение не увеличивает бонус.")
                }
                if (row.subtitle.isNotBlank()) Text(row.subtitle, color = Share.colors.highlight)
                if (row.description.isNotBlank()) RichDescription(row.description)
                row.item?.data?.get("prereq").objectValue().text("text").takeIf { it.isNotBlank() }?.let { ShareHint(it) }
            }
        })
}
