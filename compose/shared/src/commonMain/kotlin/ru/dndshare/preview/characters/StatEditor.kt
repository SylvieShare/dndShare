package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun StatEditor(editor:SheetEditor,derived:DndDerivedValues,id:String,skill:String?,savingThrow:Boolean=false,close:()->Unit) {
    val sheet=editor.sheet
    val index = creationStats.indexOf(id)
    val ability = derived.metadata.suggests["16"]?.find { it.id == index + 1L }
    val heading = ability?.value ?: statTitles[index]
    val tint = ability?.color?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)
        ?.let { Color(it or 0xff000000.toInt()) } ?: statPalette[index]
    val title = if (skill == null) heading else derived.baseSkillTitle(skill) ?: "Свой навык"
    val section = when {
        skill != null -> StatSection.Skill
        savingThrow -> StatSection.Save
        else -> StatSection.Ability
    }
    var draft by remember(id, section, skill) { mutableStateOf(StatDraft.read(sheet,id,section,skill)) }
    val current = draft
    val changed = current != null && !current.current(sheet)
    val patches = if (!changed && current?.valid == true) current.changes(sheet) else emptyList()
    val engine = LocalSheetEngine.current
    val preview = rememberRequest(derived, patches, engine) {
        if (patches.isEmpty()) derived else {
            val next = sheet.copy(data = applySheetPatches(sheet.data, patches))
            DndDerivedValues(next, derived.items, derived.metadata).evaluate(engine, partial = true)
        }
    }
    val total = (if (patches.isEmpty()) derived else preview.value)?.let { result ->
        val stats = result.metrics.stats.getValue(id)
        when (section) {
            StatSection.Ability -> result.score(id).toString()
            StatSection.Save -> signed(stats.save.total)
            StatSection.Skill -> stats.skills[skill]?.total?.let(::signed)
        }
    }
    var removing by remember { mutableStateOf(false) }
    if (removing && current!=null) {
        ShareDialog(onDismissRequest={ removing=false },title={ ShareHeading("Удалить навык?") },
            text={ Text(title) },confirmButton={ ShareButton({
                editor.checked(close) { current.changes(sheet,remove=true) }
            },enabled=editor.enabled && !changed) { Text("Удалить") } },
            dismissButton={ ShareTextButton({ removing=false }) { Text("Отмена") } })
        return
    }
    val enabled = editor.enabled && !changed
    val canSave = enabled && patches.isNotEmpty()
    ShareEditorPanel(
        compact = LocalWindow.current == ShareWindow.Phone,
        close = close,
        width = 460.dp,
        title = {
            Row(Modifier.weight(1f).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!ability?.iconImageUrl.isNullOrBlank()) {
                    Artwork(ability.iconImageUrl, heading, Modifier.size(36.dp), handbook = true, fit = true)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(when (section) {
                        StatSection.Ability -> "Характеристика"
                        StatSection.Save -> "Спасбросок"
                        StatSection.Skill -> "Навык · $heading"
                    }, fontSize = 11.sp, lineHeight = 14.sp, color = Share.colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(title, style = MaterialTheme.typography.displayLarge, fontSize = 23.sp,
                        lineHeight = 25.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val result = if (current?.valid == true && !changed) total ?: "…" else "—"
                ShareEditorTotal("Итого", result, tint)
            }
            ShareIconButton(close) { Icon(painterResource(Res.drawable.lucide_x), "Закрыть", Modifier.size(18.dp)) }
        },
        actions = {
            ShareEditorActions("Отмена", "Сохранить", canSave, close) { editor.apply(patches, close) }
        },
    ) {
        when {
            changed -> ShareHint("Характеристика изменилась. Откройте её заново.")
            current == null -> ShareHint("У поля другой формат. Проверьте данные листа.")
            else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (section == StatSection.Ability) {
                    val active = derived.metrics.stats.getValue(id)
                    StatBaseField(current.score, enabled) { draft = current.edit(score = it) }
                    if (active.bonus != 0) ShareValueRow("От состояний", signed(active.bonus))
                    if (active.minimum > 0) ShareValueRow("Минимум", active.minimum.toString())
                } else {
                    if (skill != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatSectionLabel("Название навыка")
                            ShareEditorInput(current.title, { draft = current.edit(title = it.take(180)) },
                                "Название навыка", Modifier.fillMaxWidth(), enabled, placeholder = title)
                        }
                    }
                    val context = RuleContext(kind = if (savingThrow) "saving_throw" else "skill_check",
                        ability = index + 1L, skill = skill?.toLongOrNull())
                    val sources = derived.rules(if (savingThrow) "save_proficiency" else "skill_proficiency", context)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!savingThrow) StatSectionLabel("Владение")
                        if (savingThrow) {
                            Row(Modifier.fillMaxWidth().heightIn(min = Share.sizes.touch)
                                .background(Share.colors.raised, MaterialTheme.shapes.small)
                                .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Icon(painterResource(Res.drawable.lucide_shield), null, Modifier.size(18.dp),
                                    tint = Share.colors.secondary)
                                Text("Владение спасброском", Modifier.weight(1f), fontSize = 13.sp)
                                ShareSwitch(current.rank == 1 || sources.isNotEmpty(), {
                                    draft = current.edit(rank = if (it) 1 else 0)
                                }, enabled = enabled && sources.isEmpty())
                            }
                        } else {
                            StatRankChoices(current.rank, enabled) { draft = current.edit(rank = it) }
                        }
                        val names = sources.map { it.sourceLabel }.filter(String::isNotBlank).distinct()
                        if (names.isNotEmpty()) ShareHint("Источник · " + names.joinToString())
                    }
                }
                StatBonusFields(current.score, enabled) { draft = current.edit(score = it) }
                if (!current.valid) {
                    val badBase = section == StatSection.Ability && current.score.base.toIntOrNull() !in 1..30
                    Text(if (badBase) "Основное значение должно быть от 1 до 30." else "Введите целое число в поле поправки.",
                        color = Share.colors.danger, fontSize = 12.sp)
                }
                if (current.removable) {
                    ShareTextButton({ removing = true }, enabled = enabled) { Text("Удалить навык", color = Share.colors.danger) }
                }
            }
        }
    }
}

@Composable
private fun StatSectionLabel(title: String) {
    Text(title, fontSize = 14.sp, lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold, color = Share.colors.text)
}

@Composable
private fun StatRankChoices(rank: Int, enabled: Boolean, change: (Int) -> Unit) {
    val labels = listOf("Нет", "Владение", "Компетентность")
    val icons = listOf(Res.drawable.lucide_minus, Res.drawable.lucide_circle_check, Res.drawable.lucide_gem)
    ShareEditorSegments(labels, rank, enabled, change) { index, color ->
        Icon(painterResource(icons[index]), null, Modifier.size(19.dp), tint = color)
    }
}

@Composable
internal fun StatBaseField(score: ScoreDraft, enabled: Boolean, limits: IntRange = 1..30, label: String = "Основное значение", update: (ScoreDraft) -> Unit) {
    val current = score.base.toIntOrNull()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { StatSectionLabel(label) }
        Row(Modifier.clip(MaterialTheme.shapes.small).background(Share.colors.raised),
            verticalAlignment = Alignment.CenterVertically) {
            ShareIconButton({ update(score.base(((current ?: 10) - 1).toString())) },
                enabled = enabled && current != null && current > limits.first) {
                Icon(painterResource(Res.drawable.lucide_minus), "Уменьшить значение", Modifier.size(16.dp))
            }
            ShareField(score.base, { if (it.length <= limits.last.toString().length && it.all(Char::isDigit)) update(score.base(it)) },
                Modifier.width(64.dp).semantics { contentDescription = label },
                enabled = enabled, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done))
            ShareIconButton({ update(score.base(((current ?: 10) + 1).toString())) },
                enabled = enabled && current != null && current < limits.last) {
                Icon(painterResource(Res.drawable.lucide_plus), "Увеличить значение", Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun StatBonusFields(score: ScoreDraft, enabled: Boolean, update: (ScoreDraft) -> Unit) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { StatSectionLabel("Бонусы") }
            ShareTextButton({ update(score.add()) }, enabled = enabled) {
                Icon(painterResource(Res.drawable.lucide_plus), null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Добавить")
            }
        }
        val amountWidth = 94.dp
        if (score.rows.any { !it.locked }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Название", Modifier.weight(1f), color = Share.colors.secondary, fontSize = 12.sp)
                Text("Значение", Modifier.width(amountWidth), color = Share.colors.secondary, fontSize = 12.sp)
                Spacer(Modifier.width(Share.sizes.touch))
            }
        }
        ShareEditorRows(score.rows, { it.rowKey }) { bonus, index, active ->
            if (bonus.locked) {
                Row(Modifier.fillMaxWidth().background(Share.colors.raised, MaterialTheme.shapes.small)
                    .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(painterResource(Res.drawable.lucide_lock_keyhole), null, Modifier.size(16.dp),
                        tint = Share.colors.secondary)
                    Column(Modifier.weight(1f)) {
                        Text(bonus.name.ifBlank { "Бонус" }, fontSize = 13.sp)
                        Text(bonus.origin.ifBlank { "От способности" }, fontSize = 11.sp, color = Share.colors.secondary)
                    }
                    Text(bonus.amount.toIntOrNull()?.let(::signed) ?: bonus.amount, fontWeight = FontWeight.SemiBold)
                }
            } else {
                val editable = enabled && active
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ShareEditorInput(bonus.name, { name ->
                        if (active) update(score.adjust(index) { edit(name = name) })
                    }, "Название бонуса", Modifier.weight(1f), editable, placeholder = "Бонус",
                        imeAction = ImeAction.Next)
                    ShareEditorInput(bonus.amount, { amount ->
                        if (active) update(score.adjust(index) { edit(amount = amount) })
                    }, "Поправка", Modifier.width(amountWidth), editable, signLabel = "Сменить знак")
                    ShareEditorRemove("Удалить бонус ${index + 1}", editable, {
                        focus.clearFocus()
                        update(score.remove(index))
                    }) { color ->
                        Icon(painterResource(Res.drawable.lucide_trash), null, Modifier.size(18.dp), tint = color)
                    }
                }
            }
        }
    }
}
